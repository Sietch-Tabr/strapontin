/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.email;

import com.resend.Resend;
import com.resend.services.webhooks.model.VerifyWebhookOptions;
import fr.strapontin.core.EmpreinteJournal;
import fr.strapontin.web.admin.LogAdminService;
import fr.strapontin.web.config.ConfigService;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Endpoint de réception des webhooks Resend, public mais
 * protégé par vérification HMAC Svix (détail : CLAUDE.md,
 * Configuration applicative).
 * @since 2.1.0
 * @author Kwaite
 */
@RestController
public class ResendWebhookController {

  private static final Logger LOG = LoggerFactory.getLogger(ResendWebhookController.class);
  private static final String EVENEMENT_BOUNCE = "email.bounced";
  private static final String EVENEMENT_PLAINTE_SPAM = "email.complained";
  private static final String EVENEMENT_SUPPRESSION_AJOUTEE = "suppression.added";
  private static final String EVENEMENT_SUPPRESSION_RETIREE = "suppression.removed";

  private final ConfigService configService;
  private final EmailAlerteService emailAlerteService;
  private final ObjectMapper objectMapper;
  private final LogAdminService logAdminService;
  private final EvenementsWebhookRecus evenementsRecus;

  /**
   * @param configService lecture du secret de signature webhook
   * @param emailAlerteService résolution du destinataire d'alerte
   * @param objectMapper désérialisation du payload webhook
   * @param logAdminService journalisation des événements reçus
   * @param evenementsRecus mémoire des événements déjà traités
   */
  public ResendWebhookController(
      final ConfigService configService,
      final EmailAlerteService emailAlerteService,
      final ObjectMapper objectMapper,
      final LogAdminService logAdminService,
      final EvenementsWebhookRecus evenementsRecus) {
    this.evenementsRecus = evenementsRecus;
    this.configService = configService;
    this.emailAlerteService = emailAlerteService;
    this.objectMapper = objectMapper;
    this.logAdminService = logAdminService;
  }

  /**
   * Reçoit un événement webhook Resend.
   * @param svixId header svix-id (identifiant unique)
   * @param svixTimestamp header svix-timestamp
   * @param svixSignature header svix-signature
   * @param corpsRaw corps brut, sensible à la moindre modification
   * @return 200, 401 (secret absent ou signature invalide) ou 500 (trace non écrite)
   */
  // Envoi d'e-mail : l'échec est journalisé, l'appelant continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  @PostMapping(value = "/api/webhooks/resend", consumes = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<Void> recevoirEvenement(
      @RequestHeader(value = "svix-id", required = false) final String svixId,
      @RequestHeader(value = "svix-timestamp", required = false) final String svixTimestamp,
      @RequestHeader(value = "svix-signature", required = false) final String svixSignature,
      @RequestBody final String corpsRaw) {

    final Optional<String> secret = configService.lireConfig("RESEND_WEBHOOK_SECRET");
    if (secret.isEmpty()) {
      LOG.warn("RESEND_WEBHOOK_SECRET absent — webhook Resend rejeté");
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
    }

    try {
      new Resend("")
          .webhooks()
          .verify(
              VerifyWebhookOptions.builder()
                  .payload(corpsRaw)
                  .addHeaders(
                      Map.of(
                          "svix-id", nvl(svixId),
                          "svix-timestamp", nvl(svixTimestamp),
                          "svix-signature", nvl(svixSignature)))
                  .secret(secret.get())
                  .build());
    } catch (Exception e) {
      // Exception large : la vérification Svix lève aussi une NumberFormatException
      // sur un svix-timestamp non numérique, qui serait sinon un 500 et une alerte.
      LOG.warn("Signature webhook Resend invalide : {}", e.getMessage());
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
    }

    if (svixId == null || svixId.isBlank()) {
      try {
        traiterEvenement(corpsRaw, svixId, false);
      } catch (TraceNonEcriteException e) {
        LOG.error("Trace d'incident Resend non écrite : {}", e.getCause().getClass().getName());
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
      }
      return ResponseEntity.ok().build();
    }
    // Réservé avant le traitement : une livraison simultanée ou déjà traitée
    // est acquittée sans effet, un échec d'alerte reste rejouable.
    final EvenementsWebhookRecus.Reservation reservation = evenementsRecus.reserver(svixId);
    if (reservation == EvenementsWebhookRecus.Reservation.REFUSEE) {
      LOG.info("Webhook Resend déjà traité ou en cours, ignoré");
      return ResponseEntity.ok().build();
    }
    final boolean abouti;
    try {
      abouti =
          traiterEvenement(
              corpsRaw, svixId, reservation == EvenementsWebhookRecus.Reservation.REPRISE);
    } catch (TraceNonEcriteException e) {
      // Sans trace écrite, la relivraison doit tout refaire : la réservation est rendue.
      LOG.error("Trace d'incident Resend non écrite : {}", e.getCause().getClass().getName());
      evenementsRecus.liberer(svixId);
      return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
    }
    evenementsRecus.terminer(svixId, abouti);
    return ResponseEntity.ok().build();
  }

  /**
   * Traite un événement webhook Resend déjà authentifié.
   * @param corpsRaw corps JSON brut de l'événement
   * @param svixId identifiant de l'événement, gardé dans logs_admin pour le rejeu
   * @param traceDejaEcrite vrai pour un rejeu : la trace existe déjà
   * @return vrai si le traitement est allé au bout, faux sur erreur
   * @throws RuntimeException (trace non écrite) si l'écriture de la trace échoue
   */
  /* package-private : visibilité élargie pour ResendWebhookControllerTest (même
   * package). */
  // Envoi d'e-mail : l'échec est journalisé, l'appelant continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  boolean traiterEvenement(
      final String corpsRaw, final String svixId, final boolean traceDejaEcrite) {
    try {
      final JsonNode racine = objectMapper.readTree(corpsRaw);
      final String type = racine.path("type").asString("");
      final String emailDestinataire = racine.path("data").path("to").path(0).asString("<inconnu>");

      // Une plainte spam menace la réputation d'envoi autant qu'un bounce :
      // même traitement.
      if (EVENEMENT_BOUNCE.equals(type)) {
        return alerter(true, emailDestinataire, svixId, traceDejaEcrite);
      } else if (EVENEMENT_PLAINTE_SPAM.equals(type)) {
        return alerter(false, emailDestinataire, svixId, traceDejaEcrite);
      } else if (EVENEMENT_SUPPRESSION_AJOUTEE.equals(type)
          || EVENEMENT_SUPPRESSION_RETIREE.equals(type)) {
        traiterEvenementSuppression(type, racine.path("data").path("email").asString("<inconnu>"));
      }
      return true;
    } catch (TraceNonEcriteException e) {
      throw e;
    } catch (Exception e) {
      // Ni pile ni message : une erreur d'analyse peut citer une adresse.
      LOG.error("Erreur lors du traitement du webhook Resend : {}", e.getClass().getName());
      return false;
    }
  }

  // La trace n'est écrite qu'une fois : un rejeu ne la répète pas.
  private boolean alerter(
      final boolean bounce,
      final String email,
      final String svixId,
      final boolean traceDejaEcrite) {
    if (!traceDejaEcrite) {
      traiterIncidentEmail(
          bounce ? "Bounce" : "Plainte spam",
          bounce ? "bounce email reçu" : "plainte spam email reçue",
          email,
          svixId);
    }
    return bounce
        ? emailAlerteService.envoyerNotificationBounce(email)
        : emailAlerteService.envoyerNotificationPlainteSpam(email);
  }

  /**
   * Journalise un incident email avec l'adresse hachée, jamais en clair dans
   * {@code logs_admin}. Mémorise {@code svixId} pour rejouer l'événement via
   * l'API Resend ({@code ResendWebhooksAdminService}).
   */
  // Toute panne d'écriture rend l'événement rejouable en entier.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private void traiterIncidentEmail(
      final String libelle, final String messageLogAdmin, final String email, final String svixId) {
    final String emailHash = EmpreinteJournal.empreinteDe(email);
    LOG.warn("{} email Resend : emailHash={}", libelle, emailHash);
    try {
      logAdminService.logAdmin(
          "warn", "web", messageLogAdmin, Map.of("email", emailHash, "svixId", nvl(svixId)));
    } catch (RuntimeException e) {
      throw new TraceNonEcriteException(e);
    }
  }

  /** Trace d'incident non écrite : l'événement est à rejouer en entier. */
  private static final class TraceNonEcriteException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private TraceNonEcriteException(final Throwable cause) {
      super("trace d'incident non écrite", cause);
    }
  }

  /**
   * Journalise un changement de la liste de suppression Resend (visibilité
   * complète via {@code ResendWebhooksAdminService.listerSuppressions} —
   * simple trace, pas une alerte, contrairement à un bounce/une plainte).
   */
  private void traiterEvenementSuppression(final String type, final String email) {
    final String emailHash = EmpreinteJournal.empreinteDe(email);
    final boolean ajoutee = EVENEMENT_SUPPRESSION_AJOUTEE.equals(type);
    logAdminService.logAdmin(
        "info",
        "web",
        ajoutee ? "ajout liste de suppression Resend" : "retrait liste de suppression Resend",
        Map.of("email", emailHash));
  }

  private static String nvl(final String valeur) {
    return valeur != null ? valeur : "";
  }
}
