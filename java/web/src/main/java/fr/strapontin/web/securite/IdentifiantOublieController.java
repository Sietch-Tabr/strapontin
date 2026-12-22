/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import fr.strapontin.core.EmpreinteJournal;
import fr.strapontin.web.ErreurMetier;
import fr.strapontin.web.admin.LogAdminService;
import fr.strapontin.web.email.EmailService;
import jakarta.annotation.PreDestroy;
import jakarta.validation.Valid;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Envoi de l'identifiant oublié à l'adresse du compte. Même réponse que le
 * compte existe ou non, envoi hors requête (la durée ne trahit pas le compte),
 * cadence par adresse et plafond horaire commun pour ménager le quota Resend.
 * @since 3.2.5
 * @author Kwaite
 */
@RestController
public class IdentifiantOublieController {

  private static final Logger LOG = LoggerFactory.getLogger(IdentifiantOublieController.class);
  private static final Duration FENETRE = Duration.ofHours(1);
  private static final String CLE_PLAFOND = "plafond";

  /* package-private : lu par les tests (même package). */
  static final int MAX_DEMANDES_PAR_ADRESSE = 3;
  /* package-private : lu par les tests (même package). */
  static final int MAX_DEMANDES_PAR_HEURE = 30;

  private final IdentifiantOublieService service;
  private final LogAdminService logAdminService;
  // Hors requête : sinon l'envoi rallonge la réponse d'un compte existant.
  private final Executor envoi;
  // Clé = adresse saisie, qu'elle corresponde ou non à un compte : le refus ne
  // révèle rien.
  private final LimiteurDebit demandesParAdresse =
      new LimiteurDebit(MAX_DEMANDES_PAR_ADRESSE, FENETRE, FENETRE.multipliedBy(2), 10_000);
  private final LimiteurDebit demandesCommunes =
      new LimiteurDebit(MAX_DEMANDES_PAR_HEURE, FENETRE, FENETRE.multipliedBy(2), 1);
  // Une trace par heure et par motif : un dépassement ne remplit pas le journal.
  private final Cache<String, Boolean> depassementsSignales =
      Caffeine.newBuilder().expireAfterWrite(FENETRE).maximumSize(2).build();

  /**
   * @param service recherche de l'identifiant et envoi de l'e-mail
   * @param logAdminService trace des dépassements de cadence
   */
  @Autowired
  public IdentifiantOublieController(
      final IdentifiantOublieService service, final LogAdminService logAdminService) {
    this(service, logAdminService, Executors.newVirtualThreadPerTaskExecutor());
  }

  /* package-private : exécuteur injecté par les tests (envoi synchrone). */
  IdentifiantOublieController(
      final IdentifiantOublieService service,
      final LogAdminService logAdminService,
      final Executor envoi) {
    this.service = service;
    this.logAdminService = logAdminService;
    this.envoi = envoi;
  }

  /**
   * Envoie l'identifiant à l'adresse du compte, s'il existe. Retourne toujours
   * 200 : aucune énumération de comptes ; au-delà de
   * {@value #MAX_DEMANDES_PAR_ADRESSE} demandes par heure pour une adresse ou
   * de {@value #MAX_DEMANDES_PAR_HEURE} pour l'ensemble, la demande est ignorée.
   * @param req le corps contenant l'adresse email
   * @return 200 dans tous les cas
   */
  @PostMapping("/api/auth/forgot-username")
  public ResponseEntity<Map<String, Object>> identifiantOublie(
      @Valid @RequestBody final IdentifiantOublieRequest req) {
    // Même réponse pour toute adresse : elle ne révèle aucun compte.
    if (service.envoiImpossible()) {
      throw new ErreurMetier(EmailService.MESSAGE_ENVOI_INDISPONIBLE, 503);
    }
    if (req.email() != null && !req.email().isBlank()) {
      final String email = req.email().strip().toLowerCase(Locale.ROOT);
      accepter(email);
    }
    return ResponseEntity.ok(Map.of("succes", true));
  }

  private void accepter(final String email) {
    if (!demandesParAdresse.autoriser(email)) {
      signalerDepassement("adresse");
      return;
    }
    if (!demandesCommunes.autoriser(CLE_PLAFOND)) {
      signalerDepassement("plafond horaire");
      return;
    }
    envoi.execute(() -> envoyer(email));
  }

  /** Laisse finir les envois en cours à l'arrêt, sans en accepter de nouveaux. */
  /* package-private : appelé par Spring à l'extinction et par les tests. */
  @PreDestroy
  @SuppressWarnings("PMD.CloseResource")
  void arreterEnvoi() {
    if (envoi instanceof ExecutorService executeur) {
      executeur.shutdown();
    }
  }

  // Ni adresse ni empreinte : le motif suffit à repérer un abus.
  private void signalerDepassement(final String motif) {
    if (depassementsSignales.asMap().putIfAbsent(motif, true) == null) {
      logAdminService.logAdmin(
          "warn", "auth", "Identifiant oublié : demandes ignorées, " + motif + " atteint");
    }
  }

  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private void envoyer(final String email) {
    try {
      service.envoyer(email);
    } catch (RuntimeException e) {
      // Ni pile ni message : une exception du client e-mail peut citer le destinataire.
      LOG.warn(
          "Envoi d'identifiant oublié échoué pour {} : {}",
          EmpreinteJournal.empreinteDe(email),
          e.getClass().getName());
    }
  }
}
