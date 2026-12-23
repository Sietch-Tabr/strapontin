/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.email;

import fr.strapontin.core.CompteurEnvoisResend;
import fr.strapontin.core.EmpreinteJournal;
import fr.strapontin.web.admin.LogAdminService;
import fr.strapontin.web.config.ConfigService;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Alertes email système (bounce, spam, backup, worker inactif,
 * digest logs_admin) — extrait d'{@code EmailService} (détail :
 * CLAUDE.md, section Resend).
 * @since 2.0.0 (extrait dans sa forme actuelle en 2.7.0)
 * @author Kwaite
 */
@Service
public class EmailAlerteService {

  private static final Logger LOG = LoggerFactory.getLogger(EmailAlerteService.class);

  // Anti-boucle : au plus une notification par heure, persistée en app_config
  // pour survivre aux redéploiements.
  private static final String CLE_DERNIERE_ALERTE_BOUNCE = "DERNIERE_ALERTE_BOUNCE_ENVOYEE";
  private static final String CLE_DERNIERE_ALERTE_SPAM = "DERNIERE_ALERTE_SPAM_ENVOYEE";
  private static final Duration INTERVALLE_MIN_ALERTE = Duration.ofMinutes(60);
  private static final String CHEMIN_ADMIN = "/admin";

  private final ConfigService configService;
  private final EmailSender emailSender;

  /* package-private : instancié uniquement par Spring (même package). */
  EmailAlerteService(final ConfigService configService, final EmailSender emailSender) {
    this.configService = configService;
    this.emailSender = emailSender;
  }

  /**
   * Retourne l'adresse destinataire des alertes système (bounce, plainte spam,
   * worker inactif, digest logs_admin) — distincte de l'expéditeur. Voir {@link
   * EmailSender#obtenirDestinataireAlerte()} pour la justification complète.
   *
   * @return l'adresse à notifier, vide si ni {@code ADMIN_ALERT_EMAIL} ni aucun
   *     admin n'existe
   */
  public Optional<String> obtenirDestinataireAlerte() {
    return emailSender.obtenirDestinataireAlerte();
  }

  /**
   * Indique si une alerte du type donné a déjà été envoyée il y a moins de
   * {@link #INTERVALLE_MIN_ALERTE} — garde-fou anti-boucle.
   */
  private boolean alerteRecente(final String cleConfig) {
    return configService
        .lireConfig(cleConfig)
        .map(Instant::parse)
        .map(derniere ->
            Duration.between(derniere, Instant.now()).compareTo(INTERVALLE_MIN_ALERTE) < 0)
        .orElse(false);
  }

  /**
   * Envoie une notification bounce (détail : CLAUDE.md, section Resend).
   * @param emailBouncee l'adresse email qui a produit le bounce
   * @return faux si l'envoi a échoué ou n'a pas pu avoir lieu (clé absente,
   *     aucun destinataire : un rejeu le retentera), vrai s'il est parti ou si
   *     une alerte récente l'a rendu inutile
   */
  // Envoi d'e-mail : l'échec est journalisé, l'appelant continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public boolean envoyerNotificationBounce(final String emailBouncee) {
    final Optional<EmailSender.ContexteEmail> ctx = emailSender.obtenirContexte();
    if (ctx.isEmpty()) {
      LOG.warn("RESEND_API_KEY absent — notification bounce non envoyée");
      return false;
    }
    if (alerteRecente(CLE_DERNIERE_ALERTE_BOUNCE)) {
      LOG.debug("Notification bounce déjà envoyée récemment — ignorée (garde-fou anti-boucle)");
      return true;
    }
    final Optional<String> destinataire = obtenirDestinataireAlerte();
    if (destinataire.isEmpty()) {
      LOG.warn("Aucun destinataire d'alerte disponible — notification bounce non envoyée");
      return false;
    }

    final String corps = EmailTemplatesAlertes.alerteBounce(emailBouncee, ctx.get().baseUrl());

    try {
      if (!emailSender.envoyer(
          ctx.get(),
          destinataire.get(),
          ctx.get().expediteur(),
          "Strapontin : bounce email : " + emailBouncee,
          corps,
          "Bounce détecté sur : "
              + emailBouncee
              + ". Consultez l'administration : "
              + ctx.get().baseUrl()
              + CHEMIN_ADMIN)) {
        return false;
      }
      configService.sauvegarderConfig(CLE_DERNIERE_ALERTE_BOUNCE, Instant.now().toString());
      LOG.info(
          "Notification bounce envoyée : emailHash={}", EmpreinteJournal.empreinteDe(emailBouncee));
    } catch (Exception e) {
      LOG.error("Échec envoi notification bounce", e);
      return false;
    }
    return true;
  }

  /**
   * Envoie une notification plainte spam, même traitement que
   * le bounce (détail : CLAUDE.md, section Resend).
   * @param emailPlaignant l'adresse email à l'origine de la plainte
   * @return faux si l'envoi a échoué ou n'a pas pu avoir lieu (clé absente,
   *     aucun destinataire), vrai s'il est parti ou jugé inutile (alerte récente)
   */
  // Envoi d'e-mail : l'échec est journalisé, l'appelant continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public boolean envoyerNotificationPlainteSpam(final String emailPlaignant) {
    final Optional<EmailSender.ContexteEmail> ctx = emailSender.obtenirContexte();
    if (ctx.isEmpty()) {
      LOG.warn("RESEND_API_KEY absent — notification plainte spam non envoyée");
      return false;
    }
    if (alerteRecente(CLE_DERNIERE_ALERTE_SPAM)) {
      LOG.debug(
          "Notification plainte spam déjà envoyée récemment — ignorée (garde-fou anti-boucle)");
      return true;
    }
    final Optional<String> destinataire = obtenirDestinataireAlerte();
    if (destinataire.isEmpty()) {
      LOG.warn("Aucun destinataire d'alerte disponible — notification plainte spam non envoyée");
      return false;
    }

    final String corps =
        EmailTemplatesAlertes.alertePlainteSpam(emailPlaignant, ctx.get().baseUrl());

    try {
      if (!emailSender.envoyer(
          ctx.get(),
          destinataire.get(),
          ctx.get().expediteur(),
          "Strapontin : plainte spam : " + emailPlaignant,
          corps,
          "Plainte spam signalée sur : "
              + emailPlaignant
              + ". Consultez l'administration : "
              + ctx.get().baseUrl()
              + CHEMIN_ADMIN)) {
        return false;
      }
      configService.sauvegarderConfig(CLE_DERNIERE_ALERTE_SPAM, Instant.now().toString());
      LOG.info(
          "Notification plainte spam envoyée : emailHash={}",
          EmpreinteJournal.empreinteDe(emailPlaignant));
    } catch (Exception e) {
      LOG.error("Échec envoi notification plainte spam", e);
      return false;
    }
    return true;
  }

  /**
   * Envoie une alerte à l'admin quand le backup nocturne a échoué.
   *
   * <p>Destinataire : {@link #obtenirDestinataireAlerte}, jamais l'expéditeur.
   *
   * @param horodatage l'horodatage du backup (YYYYMMDD_HHMMSS), ou chaîne vide
   * @param raison la commande bash ayant déclenché l'échec, ou chaîne vide
   */
  // Envoi d'e-mail : l'échec est journalisé, l'appelant continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public void envoyerAlerteBackup(final String horodatage, final String raison) {
    Objects.requireNonNull(horodatage, "horodatage");
    Objects.requireNonNull(raison, "raison");
    final Optional<EmailSender.ContexteEmail> ctx = emailSender.obtenirContexte();
    if (ctx.isEmpty()) {
      LOG.warn("RESEND_API_KEY absent — alerte backup non envoyée");
      return;
    }
    final Optional<String> destinataire = obtenirDestinataireAlerte();
    if (destinataire.isEmpty()) {
      LOG.warn("Aucun destinataire d'alerte disponible — alerte backup non envoyée");
      return;
    }

    final String corps =
        EmailTemplatesAlertes.alerteBackup(horodatage, raison, ctx.get().baseUrl());

    final String sujet = "Strapontin : échec backup nocturne";
    final String texte =
        "Échec du backup nocturne. Démarré le : %s.%s Consultez l'administration : %s/admin"
            .formatted(
                DatesAlerte.depuisHorodatageBackup(horodatage),
                raison.isBlank() ? "" : " Raison : " + raison + ".",
                ctx.get().baseUrl());
    try {
      if (!emailSender.envoyer(
          ctx.get(), destinataire.get(), ctx.get().expediteur(), sujet, corps, texte)) {
        return;
      }
      LOG.info("Alerte backup envoyée");
    } catch (Exception e) {
      LOG.error("Échec envoi alerte backup", e);
    }
  }

  /**
   * Envoie une alerte à l'admin quand le contrôle d'intégrité AIDE détecte une
   * modification de fichier hors déploiement légitime sur un LXC prod/dev.
   *
   * <p>Destinataire : {@link #obtenirDestinataireAlerte} , jamais l'expéditeur.
   *
   * @param detail sortie résumée d'{@code aide --check}
   */
  // Envoi d'e-mail : l'échec est journalisé, l'appelant continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public void envoyerAlerteIntegrite(final String detail) {
    final Optional<EmailSender.ContexteEmail> ctx = emailSender.obtenirContexte();
    if (ctx.isEmpty()) {
      LOG.warn("RESEND_API_KEY absent — alerte intégrité non envoyée");
      return;
    }
    final Optional<String> destinataire = obtenirDestinataireAlerte();
    if (destinataire.isEmpty()) {
      LOG.warn("Aucun destinataire d'alerte disponible — alerte intégrité non envoyée");
      return;
    }

    final String corps = EmailTemplatesAlertes.alerteIntegrite(detail, ctx.get().baseUrl());
    final String sujet = "Strapontin : alerte contrôle d'intégrité";
    try {
      if (!emailSender.envoyer(
          ctx.get(),
          destinataire.get(),
          ctx.get().expediteur(),
          sujet,
          corps,
          "Modification de fichier détectée hors déploiement légitime : "
              + detail
              + ". Consultez l'administration : "
              + ctx.get().baseUrl()
              + CHEMIN_ADMIN)) {
        return;
      }
      LOG.info("Alerte intégrité envoyée");
    } catch (Exception e) {
      LOG.error("Échec envoi alerte intégrité", e);
    }
  }

  /**
   * Envoie une alerte à l'admin quand le worker est inactif au-delà du seuil.
   *
   * @param email l'adresse email de l'administrateur
   * @param derniereActiviteIso la date ISO du dernier job complété, ou null
   * @param heuresInactivite seuil d'inactivité annoncé dans l'alerte
   * @return {@code true} si l'alerte est partie
   */
  // Envoi d'e-mail : l'échec est journalisé, l'appelant continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public boolean envoyerAlerteWorkerInactif(
      final String email, final String derniereActiviteIso, final int heuresInactivite) {
    final Optional<EmailSender.ContexteEmail> ctx = emailSender.obtenirContexte();
    if (ctx.isEmpty()) {
      LOG.warn("RESEND_API_KEY absent — alerte worker non envoyée");
      return false;
    }

    final String quand = DatesAlerte.depuisInstantIso(derniereActiviteIso);
    final String detail =
        DatesAlerte.INCONNUE.equals(quand)
            ? "Aucune tâche terminée n'est enregistrée."
            : "Dernière tâche terminée le %s.".formatted(quand);

    final String corps =
        EmailTemplatesAlertes.alerteWorker(detail, heuresInactivite, ctx.get().baseUrl());

    final String sujet = "Strapontin : worker inactif";
    try {
      if (!emailSender.envoyer(
          ctx.get(),
          email,
          ctx.get().expediteur(),
          sujet,
          corps,
          "Worker inactif depuis plus de %d heures. %s Consultez l'administration : %s/admin"
              .formatted(heuresInactivite, detail, ctx.get().baseUrl()))) {
        return false;
      }
      LOG.info("Alerte worker envoyée : emailHash={}", EmpreinteJournal.empreinteDe(email));
      return true;
    } catch (Exception e) {
      LOG.error("Échec envoi alerte worker", e);
      return false;
    }
  }

  /**
   * Envoie une alerte quota Resend (80%, détail : CLAUDE.md,
   * section Resend) sans consommer le garde-fou dur.
   * @param email l'adresse email de l'administrateur
   * @param compteur le compteur courant ayant déclenché le seuil
   * @return {@code true} si effectivement envoyé
   */
  // Envoi d'e-mail : l'échec est journalisé, l'appelant continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public boolean envoyerAlerteQuotaResend(final String email, final CompteurEnvoisResend compteur) {
    Objects.requireNonNull(compteur, "compteur");
    final Optional<EmailSender.ContexteEmail> ctx = emailSender.obtenirContexte();
    if (ctx.isEmpty()) {
      LOG.warn("RESEND_API_KEY absent — alerte quota Resend non envoyée");
      return false;
    }

    final String corps =
        EmailTemplatesAlertes.alerteQuotaResend(
            compteur.envoyesJour(),
            GestionQuotaResend.LIMITE_JOUR,
            compteur.envoyesMois(),
            GestionQuotaResend.LIMITE_MOIS,
            ctx.get().baseUrl());
    final String sujet = "Strapontin : quota Resend proche de la limite";
    try {
      if (!emailSender.envoyer(
          ctx.get(),
          email,
          ctx.get().expediteur(),
          sujet,
          corps,
          "Quota Resend : jour %d/%d, mois %d/%d. Consultez l'administration : %s/admin"
              .formatted(
                  compteur.envoyesJour(),
                  GestionQuotaResend.LIMITE_JOUR,
                  compteur.envoyesMois(),
                  GestionQuotaResend.LIMITE_MOIS,
                  ctx.get().baseUrl()))) {
        return false;
      }
      LOG.info("Alerte quota Resend envoyée : emailHash={}", EmpreinteJournal.empreinteDe(email));
      return true;
    } catch (Exception e) {
      LOG.error("Échec envoi alerte quota Resend", e);
      return false;
    }
  }

  /**
   * @return {@code true} si un service d'envoi d'emails est configuré
   */
  public boolean envoiDisponible() {
    return emailSender.obtenirContexte().isPresent();
  }

  /**
   * Envoie un digest des nouvelles entrées {@code logs_admin}
   * de niveau erreur.
   * @param email l'adresse email de l'administrateur
   * @param erreurs les entrées d'erreur à inclure (non vide)
   * @return {@code true} si effectivement envoyé (sinon curseur
   *     non avancé côté appelant)
   */
  // Envoi d'e-mail : l'échec est journalisé, l'appelant continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public boolean envoyerAlerteLogsAdmin(
      final String email, final List<LogAdminService.EntreeLogAdmin> erreurs) {
    Objects.requireNonNull(erreurs, "erreurs");
    final Optional<EmailSender.ContexteEmail> ctx = emailSender.obtenirContexte();
    if (ctx.isEmpty()) {
      LOG.warn("RESEND_API_KEY absent — alerte logs admin non envoyée");
      return false;
    }

    final String corps = EmailTemplatesAlertes.alerteLogsAdmin(erreurs, ctx.get().baseUrl());
    final String sujet = "Strapontin : " + erreurs.size() + " nouvelle(s) erreur(s) admin";
    try {
      if (!emailSender.envoyer(
          ctx.get(),
          email,
          ctx.get().expediteur(),
          sujet,
          corps,
          erreurs.size()
              + " nouvelle(s) erreur(s) dans logs_admin. Consultez l'administration : "
              + ctx.get().baseUrl()
              + CHEMIN_ADMIN)) {
        return false;
      }
      LOG.info(
          "Alerte logs admin envoyée : emailHash={} nb={}",
          EmpreinteJournal.empreinteDe(email),
          erreurs.size());
      return true;
    } catch (Exception e) {
      LOG.error("Échec envoi alerte logs admin", e);
      return false;
    }
  }
}
