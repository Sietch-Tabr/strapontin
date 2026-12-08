/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.notification;

import com.resend.Resend;
import com.resend.services.emails.model.CreateEmailOptions;
import fr.strapontin.worker.ConfigServiceWorker;
import fr.strapontin.worker.quota.GestionQuotaResendWorker;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Envoi email (Resend) du digest de notification, pour un utilisateur
 * donné — extrait de {@link NotificationDigestService}.
 * @since 2.9.1
 * @author Kwaite
 */
class NotificationEmailDigestService {

  private static final Logger LOG = LoggerFactory.getLogger(NotificationEmailDigestService.class);

  private final ConfigServiceWorker configService;
  private final GestionQuotaResendWorker gestionQuotaResendWorker;
  private final FabriqueResend fabriqueResend;
  private final SignalementCanalPerdu signalementCanalPerdu;

  /* package-private : instancié uniquement par NotificationDigestService (même
   * package). */
  NotificationEmailDigestService(
      final ConfigServiceWorker configService,
      final GestionQuotaResendWorker gestionQuotaResendWorker,
      final FabriqueResend fabriqueResend,
      final NamedParameterJdbcTemplate jdbc) {
    this.configService = configService;
    this.gestionQuotaResendWorker = gestionQuotaResendWorker;
    this.fabriqueResend = fabriqueResend;
    this.signalementCanalPerdu = new SignalementCanalPerdu(jdbc);
  }

  /**
   * @return {@code true} si une clé Resend est configurée
   */
  /* package-private : appelé par NotificationDigestService (même package). */
  boolean serviceDisponible() {
    return configService.lireConfig("RESEND_API_KEY").isPresent();
  }

  /* package-private : appelé par NotificationDigestService (même package). */
  // Tâche planifiée : l'erreur est journalisée, le cycle continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  boolean envoyerEmail(
      final String userId,
      final String email,
      final List<NotificationDigestService.ConcertNotif> concerts,
      final NotificationDigestService.ConfigNotifUser config) {
    if (concerts.isEmpty()) {
      return false;
    }
    final Optional<String> cle = configService.lireConfig("RESEND_API_KEY");
    if (cle.isEmpty()) {
      LOG.debug("RESEND_API_KEY absent — digest email ignoré");
      return false;
    }
    // Le signalement du dernier appareil retiré rejoint le digest du même cycle.
    final String signalement =
        config.canalPerdu() ? EmailCompteTemplate.corpsCanalPerdu(config.causeCanalPerdu()) : null;
    try {
      // Composé avant de réserver : un échec de composition ne consomme aucun envoi.
      final CreateEmailOptions options = composer(email, concerts, signalement);
      if (!gestionQuotaResendWorker.reserverEnvoi()) {
        // notification_envoyee_le n'est pas marquée pour ce canal : retenté au
        // prochain cycle de digest plutôt que perdu.
        return false;
      }
      final Resend resend = fabriqueResend.creer(cle.get());
      resend.emails().send(options);
      LOG.info("Digest email envoyé : userId={} ({} concert(s))", userId, concerts.size());
    } catch (Exception e) {
      LOG.error("Échec envoi digest email : userId={}", userId, e);
      return false;
    }
    if (signalement != null) {
      marquerSignale(userId);
    }
    return true;
  }

  private CreateEmailOptions composer(
      final String email,
      final List<NotificationDigestService.ConcertNotif> concerts,
      final String signalement) {
    final String expediteur = configService.lireConfig("CONTACT_EMAIL").orElse("");
    final String baseUrl = configService.lireConfig("PUBLIC_BASE_URL").orElse("");
    final List<NotificationDigestService.ConcertNotif> ordonnes =
        CompositionMessage.annulationsDabord(concerts);
    final String sujet = CompositionMessage.sujetEmail(ordonnes);
    return CreateEmailOptions.builder()
        .from(expediteur)
        .replyTo(expediteur)
        .to(List.of(email))
        .subject(sujet)
        .html(EmailDigestTemplate.construireCorpsEmail(sujet, ordonnes, baseUrl, signalement))
        .text(EmailDigestTemplate.construireTexteEmail(sujet, ordonnes, baseUrl, signalement))
        .build();
  }

  // Le message est parti : un échec d'écriture ne doit pas le faire
  // renvoyer au cycle suivant.
  private void marquerSignale(final String userId) {
    try {
      signalementCanalPerdu.marquerSignale(userId);
    } catch (DataAccessException e) {
      LOG.error("Signalement du canal perdu non enregistré : userId={}", userId, e);
    }
  }
}
