/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import fr.strapontin.core.GenerateurSecrets;
import fr.strapontin.web.ApresCommit;
import fr.strapontin.web.ErreurMetier;
import fr.strapontin.web.email.EmailService;
import fr.strapontin.web.email.EmailServiceAdmin;
import fr.strapontin.web.email.EmailServiceSecurite;
import fr.strapontin.web.securite.VerificationRepository;
import fr.strapontin.web.utilisateur.UtilisateurRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service d'administration : gestion des comptes utilisateurs — VAPID
 * délégué à {@link VapidService}, config applicative à {@link
 * ConfigAdminService}, stats jobs à {@link JobsAdminService}.
 * @since 2.1.0
 * @author Kwaite
 */
@Service
public class AdminService {

  private static final String SOURCE_ADMIN = "admin";
  private static final String CLE_EMAIL = "email";
  private static final String CLE_USER_ID = "userId";
  private static final String CLE_PAR_ADMIN = "parAdmin";
  private static final String NIVEAU_WARN = "warn";
  private static final String CLE_USERNAME = "username";

  private final NamedParameterJdbcTemplate jdbc;
  private final EmailService emailService;
  private final EmailServiceAdmin emailServiceAdmin;
  private final EmailServiceSecurite emailServiceSecurite;
  private final AdminUtilisateursListingService adminUtilisateursListingService;
  private final AdminModificationUtilisateurService adminModificationUtilisateurService;
  private final LogAdminService logAdminService;
  private final VerificationRepository verificationRepository;
  private AdminService self;
  private final BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder();

  /**
   * Injection Spring : accès JDBC, services email/vérification/logs admin,
   * et les deux services délégués pour le listing/la modification
   * d'utilisateurs (paramètres homonymes des champs).
   */
  // 8 collaborateurs Spring distincts à responsabilité unique — pas de sous-ensemble
  // regroupable sans mélanger des responsabilités indépendantes.
  @SuppressWarnings("PMD.ExcessiveParameterList")
  public AdminService(
      final NamedParameterJdbcTemplate jdbc,
      final EmailService emailService,
      final EmailServiceAdmin emailServiceAdmin,
      final EmailServiceSecurite emailServiceSecurite,
      final AdminUtilisateursListingService adminUtilisateursListingService,
      final AdminModificationUtilisateurService adminModificationUtilisateurService,
      final LogAdminService logAdminService,
      final VerificationRepository verificationRepository) {
    this.jdbc = jdbc;
    this.emailService = emailService;
    this.emailServiceAdmin = emailServiceAdmin;
    this.emailServiceSecurite = emailServiceSecurite;
    this.adminUtilisateursListingService = adminUtilisateursListingService;
    this.adminModificationUtilisateurService = adminModificationUtilisateurService;
    this.logAdminService = logAdminService;
    this.verificationRepository = verificationRepository;
  }

  /**
   * @param self le service vu à travers son mandataire transactionnel
   */
  @Autowired
  public void setSelf(@Lazy final AdminService self) {
    this.self = Objects.requireNonNull(self);
  }

  /**
   * Retourne une page d'utilisateurs avec leur dernière activité et compteurs
   * de suivi.
   *
   * @param page numéro de page (0-indexé)
   * @return page d'utilisateurs triés par date de création
   */
  public ReponseUtilisateursAdmin listerUtilisateurs(final int page) {
    return adminUtilisateursListingService.lister(page);
  }

  /**
   * Crée un compte utilisateur et envoie un email d'invitation (atomique).
   *
   * @param email email du nouvel utilisateur
   * @param adminId identifiant de l'admin demandeur
   * @param baseUrl URL de base pour construire le lien d'invitation
   * @return résultat de la création, vide si l'email est déjà pris
   */
  public Optional<ResultatCreation> creerUtilisateur(
      final String email, final String adminId, final String baseUrl) {
    // Envoi après validation : sinon un lien mort peut partir.
    return self.enregistrerCompte(email, adminId, baseUrl)
        .map(r ->
            new ResultatCreation(
                r.email(),
                r.identifiant(),
                r.lienReset(),
                emailService.envoyerInvitation(r.email(), r.lienReset())));
  }

  /* package-private : écritures de creerUtilisateur, dans leur transaction. */
  @Transactional
  Optional<ResultatCreation> enregistrerCompte(
      final String email, final String adminId, final String baseUrl) {
    Objects.requireNonNull(adminId);
    Objects.requireNonNull(email, "email");
    final boolean emailExistant =
        !jdbc.queryForList(
                "SELECT 1 FROM users WHERE email = :email", Map.of(CLE_EMAIL, email), Integer.class)
            .isEmpty();
    if (emailExistant) {
      return Optional.empty();
    }

    final String userId = UUID.randomUUID().toString();
    final String usernameTemp = "u_" + GenerateurSecrets.genererHex(4);
    final String motDePasseTemp = GenerateurSecrets.genererToken(12);
    final String hashMdp = bcrypt.encode(motDePasseTemp);

    final Map<String, Object> paramsUser = new HashMap<>();
    paramsUser.put("id", userId);
    paramsUser.put(CLE_EMAIL, email);
    paramsUser.put(CLE_USERNAME, usernameTemp);
    paramsUser.put("displayUsername", usernameTemp);
    jdbc.update(
        """
        INSERT INTO users (id, email, email_verified, role, username, display_username,
                           must_change_credentials, created_at, updated_at)
        VALUES (:id, :email, false, 'user', :username, :displayUsername,
                true, now(), now())
        """,
        paramsUser);
    // Préférences par défaut du schéma (email hebdomadaire) : sans ligne,
    // le digest ignore le compte.
    jdbc.update(
        "INSERT INTO user_config (user_id) VALUES (:id) ON CONFLICT DO NOTHING",
        Map.of("id", userId));

    final String accountId = UUID.randomUUID().toString();
    jdbc.update(
        """
        INSERT INTO accounts (id, account_id, provider_id, user_id, password, created_at, updated_at)
        VALUES (:id, :accountId, 'credential', :userId, :password, now(), now())
        """,
        Map.of("id", accountId, "accountId", userId, CLE_USER_ID, userId, "password", hashMdp));

    final String token = GenerateurSecrets.genererToken(32);
    final Instant expiresAt = Instant.now().plus(7, ChronoUnit.DAYS);
    verificationRepository.inserer(
        UUID.randomUUID().toString(),
        "invite:" + email,
        GenerateurSecrets.sha256Hex(token),
        expiresAt);

    final String lienReset = baseUrl + "/reset-password?token=" + token;
    logAdminService.logAdmin(
        "info", SOURCE_ADMIN, "compte créé", Map.of(CLE_USER_ID, userId, CLE_PAR_ADMIN, adminId));

    return Optional.of(new ResultatCreation(email, usernameTemp, lienReset, false));
  }

  /**
   * Met à jour un utilisateur ; une rétrogradation d'admin est refusée (voir
   * {@link AdminRevocationService#initierRevocationAdmin}).
   * @param requete champs à modifier (nom, email, rôle, tous optionnels)
   * @throws ErreurMetier si invalide, email pris, ou rétrogradation d'admin
   */
  public void modifierUtilisateur(
      final String userId, final RequeteModifierUtilisateur requete, final String adminId) {
    adminModificationUtilisateurService.modifierUtilisateur(userId, requete, adminId);
  }

  /**
   * Supprime un compte utilisateur et notifie l'utilisateur par email.
   *
   * @param userId identifiant de l'utilisateur à supprimer
   * @param adminId identifiant de l'admin demandeur
   */
  @Transactional
  public void supprimerUtilisateur(final String userId, final String adminId) {
    Objects.requireNonNull(adminId);
    Objects.requireNonNull(userId);
    final List<Map<String, Object>> cible =
        jdbc.queryForList(
            "SELECT email, username FROM users WHERE id = :userId", Map.of(CLE_USER_ID, userId));
    final int supprimes =
        Objects.requireNonNullElse(
            jdbc.queryForObject(
                UtilisateurRepository.SUPPRIMER_SAUF_DERNIER_ADMIN,
                Map.of(CLE_USER_ID, userId),
                Integer.class),
            0);
    if (supprimes == 0 && !cible.isEmpty()) {
      // Un admin en cours de révocation n'emporte pas le dernier permanent.
      throw new ErreurMetier("Impossible de supprimer le seul compte administrateur.", 409);
    }
    if (!cible.isEmpty()) {
      // Les sessions ne référencent pas le compte par clé étrangère.
      supprimerSessions(cible.get(0).get(CLE_USERNAME));
    }
    logAdminService.logAdmin(
        NIVEAU_WARN,
        SOURCE_ADMIN,
        "compte supprimé",
        Map.of(CLE_USER_ID, userId, CLE_PAR_ADMIN, adminId));
    if (!cible.isEmpty()) {
      final String adresse = (String) cible.get(0).get(CLE_EMAIL);
      ApresCommit.executer(() -> emailServiceAdmin.envoyerSuppressionCompte(adresse));
    }
  }

  /**
   * Envoie un email de réinitialisation — le lien est toujours retourné
   * ({@link ResultatReset#lienReset()}), au contrôleur de l'exposer.
   * @param userId identifiant de l'utilisateur cible
   * @param adminId identifiant de l'admin demandeur
   * @param baseUrl URL de base pour construire le lien
   * @return le résultat (email + lien) si l'utilisateur existe, vide sinon
   */
  public Optional<ResultatReset> reinitialiserMdp(
      final String userId, final String adminId, final String baseUrl) {
    return self.enregistrerReinitialisation(userId, adminId, baseUrl)
        .map(r ->
            new ResultatReset(
                r.email(),
                r.lienReset(),
                emailService.envoyerResetMotDePasse(r.email(), r.lienReset())));
  }

  /* package-private : écritures de reinitialiserMdp, dans leur transaction. */
  @Transactional
  Optional<ResultatReset> enregistrerReinitialisation(
      final String userId, final String adminId, final String baseUrl) {
    Objects.requireNonNull(adminId);
    Objects.requireNonNull(userId);
    final List<Map<String, Object>> cible =
        jdbc.queryForList(
            "SELECT id, email FROM users WHERE id = :userId", Map.of(CLE_USER_ID, userId));
    if (cible.isEmpty()) {
      return Optional.empty();
    }

    final String email = (String) cible.get(0).get(CLE_EMAIL);
    final String prefixeReset = "reset:" + email;
    verificationRepository.supprimerParIdentifiant(prefixeReset);

    final String token = GenerateurSecrets.genererToken(32);
    final Instant expiresAt = Instant.now().plus(1, ChronoUnit.HOURS);
    verificationRepository.inserer(
        UUID.randomUUID().toString(), prefixeReset, GenerateurSecrets.sha256Hex(token), expiresAt);

    final String lienReset = baseUrl + "/reset-password?token=" + token;
    logAdminService.logAdmin(
        NIVEAU_WARN,
        SOURCE_ADMIN,
        "mot de passe réinitialisé",
        Map.of(CLE_USER_ID, userId, CLE_PAR_ADMIN, adminId));

    return Optional.of(new ResultatReset(email, lienReset, false));
  }

  /**
   * Réinitialise la 2FA TOTP (efface le secret, désactive) — pour un
   * utilisateur ayant perdu l'accès à son authenticator (ou secret
   * désynchronisé) : reconnexion sans code, puis ré-enrôlement.
   * @param userId identifiant de l'utilisateur cible
   * @param adminId identifiant de l'admin à l'origine de l'action
   * @return {@code true} si l'utilisateur existait, {@code false} sinon
   */
  public boolean reinitialiserTotp(final String userId, final String adminId) {
    Objects.requireNonNull(adminId);
    Objects.requireNonNull(userId);
    final List<Map<String, Object>> cible =
        jdbc.queryForList(
            "SELECT email FROM users WHERE id = :userId", Map.of(CLE_USER_ID, userId));
    if (cible.isEmpty()) {
      return false;
    }

    jdbc.update(
        "UPDATE users SET two_factor_secret = NULL, two_factor_enabled = false,"
            + " totp_failure_count = 0 WHERE id = :id",
        Map.of("id", userId));
    final String adresse = (String) cible.get(0).get(CLE_EMAIL);
    ApresCommit.executer(() -> emailService.envoyer2faReinitialisee(adresse));
    logAdminService.logAdmin(
        NIVEAU_WARN,
        SOURCE_ADMIN,
        "TOTP réinitialisé",
        Map.of(CLE_USER_ID, userId, CLE_PAR_ADMIN, adminId));
    return true;
  }

  /**
   * Révoque immédiatement toutes les sessions d'un utilisateur — indépendant
   * de la révocation admin ({@link
   * AdminRevocationService#initierRevocationAdmin}, rétrogradation de rôle).
   * @param userId identifiant de l'utilisateur cible
   * @param adminId identifiant de l'admin à l'origine de l'action
   * @return {@code true} si l'utilisateur existait, {@code false} sinon
   */
  public boolean revoquerToutesSessions(final String userId, final String adminId) {
    Objects.requireNonNull(adminId);
    Objects.requireNonNull(userId);
    final List<Map<String, Object>> cible =
        jdbc.queryForList(
            "SELECT username FROM users WHERE id = :userId", Map.of(CLE_USER_ID, userId));
    if (cible.isEmpty()) {
      return false;
    }

    final int supprimees = supprimerSessions(cible.get(0).get(CLE_USERNAME));
    logAdminService.logAdmin(
        NIVEAU_WARN,
        SOURCE_ADMIN,
        "sessions révoquées",
        Map.of(CLE_USER_ID, userId, CLE_PAR_ADMIN, adminId, "sessionsSupprimees", supprimees));
    return true;
  }

  // Un compte sans username n'a aucune session à supprimer.
  private int supprimerSessions(final Object username) {
    if (username == null) {
      return 0;
    }
    return jdbc.update(
        "DELETE FROM SPRING_SESSION WHERE PRINCIPAL_NAME = :username",
        Map.of(CLE_USERNAME, username));
  }

  /**
   * Verrouille immédiatement un compte suspecté compromis — bloque toute
   * nouvelle connexion et révoque les sessions déjà ouvertes.
   * @param userId identifiant de l'utilisateur cible
   * @param adminId identifiant de l'admin à l'origine de l'action
   * @return {@code true} si l'utilisateur existait, {@code false} sinon
   */
  public boolean verrouillerCompte(final String userId, final String adminId) {
    Objects.requireNonNull(adminId);
    Objects.requireNonNull(userId);
    final List<Map<String, Object>> cible =
        jdbc.queryForList(
            "SELECT username, email FROM users WHERE id = :userId", Map.of(CLE_USER_ID, userId));
    if (cible.isEmpty()) {
      return false;
    }

    final int verrouilles =
        jdbc.update(
            """
            WITH admins AS (
              SELECT id, revocation_admin_le, verrouille FROM users
              WHERE role = 'admin' ORDER BY id FOR UPDATE)
            UPDATE users SET verrouille = true
            WHERE id = :id
              AND (role <> 'admin' OR revocation_admin_le IS NOT NULL OR EXISTS (
                SELECT 1 FROM admins
                WHERE id <> :id AND revocation_admin_le IS NULL AND NOT verrouille))
            """,
            Map.of("id", userId));
    if (verrouilles == 0) {
      throw new ErreurMetier("Impossible de verrouiller le seul compte administrateur.", 409);
    }
    final int supprimees = supprimerSessions(cible.get(0).get(CLE_USERNAME));
    final String adresse = (String) cible.get(0).get(CLE_EMAIL);
    ApresCommit.executer(() -> emailServiceSecurite.envoyerCompteVerrouille(adresse));
    logAdminService.logAdmin(
        NIVEAU_WARN,
        SOURCE_ADMIN,
        "compte verrouillé",
        Map.of(CLE_USER_ID, userId, CLE_PAR_ADMIN, adminId, "sessionsSupprimees", supprimees));
    return true;
  }

  /**
   * Déverrouille un compte précédemment verrouillé.
   * @param userId identifiant de l'utilisateur cible
   * @param adminId identifiant de l'admin à l'origine de l'action
   * @return {@code true} si l'utilisateur existait, {@code false} sinon
   */
  public boolean deverrouillerCompte(final String userId, final String adminId) {
    Objects.requireNonNull(adminId);
    Objects.requireNonNull(userId);
    final List<Map<String, Object>> cible =
        jdbc.queryForList("SELECT id FROM users WHERE id = :userId", Map.of(CLE_USER_ID, userId));
    if (cible.isEmpty()) {
      return false;
    }

    jdbc.update("UPDATE users SET verrouille = false WHERE id = :id", Map.of("id", userId));
    logAdminService.logAdmin(
        NIVEAU_WARN,
        SOURCE_ADMIN,
        "compte déverrouillé",
        Map.of(CLE_USER_ID, userId, CLE_PAR_ADMIN, adminId));
    return true;
  }

  /**
   * Retourne les N derniers logs admin.
   *
   * @return liste des entrées de log
   */
  public List<LogAdminService.EntreeLogAdmin> lireLogsAdmin() {
    return logAdminService.lireLogs(200);
  }
}
