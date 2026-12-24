/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import fr.strapontin.core.RetrySerialisable;
import fr.strapontin.web.ApresCommit;
import fr.strapontin.web.ErreurMetier;
import fr.strapontin.web.email.EmailServiceAdmin;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Révocation différée (préavis 7 jours) du rôle administrateur — extrait
 * d'{@link AdminService} pour rester sous la limite de 500 lignes par fichier.
 *
 * @since 2.9.1
 * @author Kwaite
 */
@Service
public class AdminRevocationService {

  private static final String CLE_USER_ID = "userId";
  private static final String SOURCE_ADMIN = "admin";
  private static final Logger LOG = LoggerFactory.getLogger(AdminRevocationService.class);
  private static final int MAX_TENTATIVES_REVOCATION = 3;
  private static final int NB_MIN_ADMINS_APRES_REVOCATION = 1;

  private final NamedParameterJdbcTemplate jdbc;
  private final EmailServiceAdmin emailServiceAdmin;
  private final LogAdminService logAdminService;
  private AdminRevocationService self;

  /**
   * @param jdbc accès JDBC
   * @param emailServiceAdmin envoi du préavis de révocation
   * @param logAdminService service de logs admin
   */
  public AdminRevocationService(
      final NamedParameterJdbcTemplate jdbc,
      final EmailServiceAdmin emailServiceAdmin,
      final LogAdminService logAdminService) {
    this.jdbc = jdbc;
    this.emailServiceAdmin = emailServiceAdmin;
    this.logAdminService = logAdminService;
  }

  /**
   * Injection par setter (pas par constructeur, évite l'auto-référence à
   * la construction) — {@link #initierRevocationAdminTransactionnel}
   * passe par le proxy AOP Spring, isolation {@code SERIALIZABLE}.
   * @param self référence proxifiée de ce bean ({@code @Lazy})
   */
  @Autowired
  public void setSelf(@Lazy final AdminRevocationService self) {
    this.self = self;
  }

  /**
   * Initie une révocation différée du rôle admin (effective dans 7 jours)
   * — réessaie jusqu'à {@value MAX_TENTATIVES_REVOCATION} fois en cas
   * d'échec de sérialisation (deux révocations concurrentes détectées par
   * PostgreSQL), sinon les deux pourraient passer la garde dernier admin.
   * @param userId identifiant de l'administrateur à révoquer
   * @param adminId identifiant de l'admin demandeur
   */
  public void initierRevocationAdmin(final String userId, final String adminId) {
    RetrySerialisable.executer(
        MAX_TENTATIVES_REVOCATION,
        LOG,
        "la révocation admin",
        () -> self.initierRevocationAdminTransactionnel(userId, adminId));
  }

  /**
   * Partie transactionnelle et isolée de {@link #initierRevocationAdmin}
   * — {@code REQUIRES_NEW} garantit une transaction dédiée même appelée
   * depuis une transaction ouverte, sinon SERIALIZABLE serait ignorée.
   * @param userId identifiant de l'administrateur à révoquer
   * @param adminId identifiant de l'admin demandeur
   * @throws ErreurMetier si seul admin restant (409) ou non admin (400)
   */
  @Transactional(isolation = Isolation.SERIALIZABLE, propagation = Propagation.REQUIRES_NEW)
  /* package-private : requis pour l'auto-invocation via le proxy self
   * (@Transactional/SERIALIZABLE). */
  void initierRevocationAdminTransactionnel(final String userId, final String adminId) {
    final List<Map<String, Object>> cible =
        jdbc.queryForList(
            "SELECT email, role::text AS role FROM users WHERE id = :id", Map.of("id", userId));
    if (cible.isEmpty()) {
      throw new ErreurMetier("Utilisateur introuvable.", 404);
    }
    if (!SOURCE_ADMIN.equals(cible.get(0).get("role"))) {
      throw new ErreurMetier("Cet utilisateur n'est pas administrateur.");
    }

    final int nbAdmins =
        Objects.requireNonNullElse(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM users WHERE role = 'admin' AND revocation_admin_le IS NULL"
                    + " AND NOT verrouille AND id <> :id",
                Map.of("id", userId),
                Integer.class),
            0);
    if (nbAdmins <= NB_MIN_ADMINS_APRES_REVOCATION) {
      throw new ErreurMetier("Impossible de révoquer le seul administrateur restant.", 409);
    }

    final Instant dateEffective = Instant.now().plus(7, ChronoUnit.DAYS);
    jdbc.update(
        "UPDATE users SET revocation_admin_le = :date WHERE id = :id",
        Map.of("date", Timestamp.from(dateEffective), "id", userId));

    final String dateFormatee =
        DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)
            .withLocale(Locale.FRANCE)
            .format(LocalDate.ofInstant(dateEffective, ZoneId.of("Europe/Paris")));

    // Après validation : un rejeu de la transaction n'envoie pas deux préavis.
    final String adresse = (String) cible.get(0).get("email");
    ApresCommit.executer(() -> {
      if (!emailServiceAdmin.envoyerPreavisRevocationAdmin(adresse, dateFormatee)) {
        logAdminService.logAdmin(
            "warn", SOURCE_ADMIN, "préavis de révocation non envoyé", Map.of(CLE_USER_ID, userId));
      }
    });
    logAdminService.logAdmin(
        "warn",
        SOURCE_ADMIN,
        "révocation admin initiée",
        Map.of(CLE_USER_ID, userId, "dateEffective", dateFormatee, "parAdmin", adminId));
  }

  /**
   * Annule une révocation admin en cours (remet revocation_admin_le à NULL).
   *
   * @param userId identifiant de l'administrateur concerné
   * @param adminId identifiant de l'admin demandeur
   * @throws ErreurMetier si l'utilisateur n'existe pas ou n'a pas de révocation
   *     en cours
   */
  public void annulerRevocationAdmin(final String userId, final String adminId) {
    Objects.requireNonNull(adminId, "adminId");
    Objects.requireNonNull(userId, CLE_USER_ID);
    final int miseAJour =
        jdbc.update(
            "UPDATE users SET revocation_admin_le = NULL WHERE id = :id"
                + " AND revocation_admin_le IS NOT NULL",
            Map.of("id", userId));
    if (miseAJour == 0) {
      throw new ErreurMetier("Aucune révocation en cours pour cet utilisateur.");
    }
    logAdminService.logAdmin(
        "info",
        SOURCE_ADMIN,
        "révocation admin annulée",
        Map.of(CLE_USER_ID, userId, "parAdmin", adminId));
  }
}
