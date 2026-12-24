/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.email;

import fr.strapontin.core.EmpreinteJournal;
import fr.strapontin.core.SaisieJournal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Alertes de sécurité envoyées à l'utilisateur lui-même — extrait d'{@link
 * EmailService} (même pattern d'envoi, {@link EmailSender}).
 * @since 3.0.0
 * @author Kwaite
 */
@Service
public class EmailServiceSecurite {

  private static final Logger LOG = LoggerFactory.getLogger(EmailServiceSecurite.class);
  // Un User-Agent arbitraire est repris dans un e-mail de sécurité : borné.
  private static final int LONGUEUR_AGENT_MAX = 200;

  private final EmailSender emailSender;

  /* package-private : instancié uniquement par Spring (même package). */
  EmailServiceSecurite(final EmailSender emailSender) {
    this.emailSender = emailSender;
  }

  /**
   * Notifie un utilisateur que son compte a été verrouillé par un admin.
   *
   * @param email l'adresse de l'utilisateur concerné
   */
  // Envoi d'e-mail : l'échec est journalisé, l'appelant continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public void envoyerCompteVerrouille(final String email) {
    final Optional<EmailSender.ContexteEmail> ctx = emailSender.obtenirContexte();
    if (ctx.isEmpty()) {
      LOG.warn("RESEND_API_KEY absent — email verrouillage compte non envoyé");
      return;
    }

    final String corps = EmailTemplatesSecurite.compteVerrouille(ctx.get().baseUrl());

    final String texte =
        """
        Votre compte a été verrouillé

        Un administrateur a verrouillé votre compte Strapontin et révoqué toutes vos
        sessions actives. Contactez l'administrateur pour en connaître la raison et
        demander le déverrouillage.
        """;

    try {
      if (!emailSender.envoyer(
          ctx.get(),
          email,
          ctx.get().expediteur(),
          "Votre compte a été verrouillé",
          corps,
          texte)) {
        return;
      }
      LOG.info(
          "Email verrouillage compte envoyé : emailHash={}", EmpreinteJournal.empreinteDe(email));
    } catch (Exception e) {
      LOG.error(
          "Échec envoi verrouillage compte : emailHash={}", EmpreinteJournal.empreinteDe(email), e);
    }
  }

  /**
   * @return {@code true} si le quota d'envoi du jour ou du mois est épuisé
   */
  public boolean quotaEpuise() {
    return emailSender.quotaEpuise();
  }

  /**
   * Rappelle son identifiant de connexion à l'utilisateur qui l'a oublié.
   *
   * @param email l'adresse du compte
   * @param identifiant l'identifiant de connexion
   */
  // Envoi d'e-mail : l'échec est journalisé, l'appelant continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public void envoyerIdentifiantOublie(final String email, final String identifiant) {
    final Optional<EmailSender.ContexteEmail> ctx = emailSender.obtenirContexte();
    if (ctx.isEmpty()) {
      LOG.warn("RESEND_API_KEY absent — email identifiant oublié non envoyé");
      return;
    }

    final String corps = EmailTemplatesSecurite.identifiantOublie(identifiant, ctx.get().baseUrl());

    final String texte =
        """
        Votre identifiant

        Vous avez demandé à retrouver votre identifiant de connexion à Strapontin :

        %s

        Connexion : %s/login

        Si vous n'êtes pas à l'origine de cette demande, ignorez cet email.
        """
            .formatted(identifiant, ctx.get().baseUrl());

    try {
      if (!emailSender.envoyer(
          ctx.get(),
          email,
          ctx.get().expediteur(),
          "Votre identifiant de connexion",
          corps,
          texte)) {
        return;
      }
      LOG.info(
          "Email identifiant oublié envoyé : emailHash={}", EmpreinteJournal.empreinteDe(email));
    } catch (Exception e) {
      // Seule la classe de l'erreur est consignée : sa pile peut citer le destinataire.
      LOG.error(
          "Échec envoi identifiant oublié : emailHash={} cause={}",
          EmpreinteJournal.empreinteDe(email),
          e.getClass().getSimpleName());
    }
  }

  /**
   * Alerte un utilisateur qu'une connexion depuis un appareil jamais vu a
   * été détectée sur son compte.
   *
   * @param email l'adresse de l'utilisateur concerné
   * @param userAgent en-tête {@code User-Agent}, repris neutralisé et tronqué
   * @param nomAppareil nom lisible de l'appareil (« PWA sur iPhone »)
   */
  // Envoi d'e-mail : l'échec est journalisé, l'appelant continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public void envoyerAlerteNouvelAppareil(
      final String email, final String userAgent, final String nomAppareil) {
    final Optional<EmailSender.ContexteEmail> ctx = emailSender.obtenirContexte();
    if (ctx.isEmpty()) {
      LOG.warn("RESEND_API_KEY absent — alerte nouvel appareil non envoyée");
      return;
    }

    final String quand = EmailTemplatesSecurite.quand(Instant.now());
    final String agent = SaisieJournal.neutraliser(userAgent, LONGUEUR_AGENT_MAX);
    final String corps =
        EmailTemplatesSecurite.alerteNouvelAppareil(nomAppareil, agent, quand, ctx.get().baseUrl());

    final String texte =
        """
        Nouvelle connexion détectée

        Une connexion depuis un appareil jamais vu a été détectée sur votre compte
        Strapontin (%s), le %s. Si c'est vous, ignorez cet email. Sinon, changez
        immédiatement votre mot de passe depuis vos paramètres.

        Détail : %s
        """
            .formatted(nomAppareil, quand, agent.isBlank() ? "User-Agent absent" : agent);

    try {
      if (!emailSender.envoyer(
          ctx.get(),
          email,
          ctx.get().expediteur(),
          "Nouvelle connexion sur votre compte",
          corps,
          texte)) {
        return;
      }
      LOG.info(
          "Alerte nouvel appareil envoyée : emailHash={}", EmpreinteJournal.empreinteDe(email));
    } catch (Exception e) {
      LOG.error(
          "Échec envoi alerte nouvel appareil : emailHash={}",
          EmpreinteJournal.empreinteDe(email),
          e);
    }
  }

  /**
   * Alerte un utilisateur que plusieurs échecs de connexion consécutifs ont
   * été détectés sur son compte.
   * @param email adresse de l'utilisateur
   * @param tentatives nombre d'échecs ayant déclenché l'alerte
   * @param minutes durée de la fenêtre de ces échecs
   * @return vrai si le message est parti
   */
  // Envoi d'e-mail : l'échec est journalisé, l'appelant continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public boolean envoyerAlerteEchecsConnexion(
      final String email, final int tentatives, final int minutes) {
    final Optional<EmailSender.ContexteEmail> ctx = emailSender.obtenirContexte();
    if (ctx.isEmpty()) {
      LOG.warn("RESEND_API_KEY absent — alerte échecs de connexion non envoyée");
      return false;
    }

    final String plage = EmailTemplatesSecurite.plage(Instant.now(), minutes);
    final String corps =
        EmailTemplatesSecurite.alerteEchecsConnexion(tentatives, plage, ctx.get().baseUrl());

    final String texte =
        """
        Plusieurs échecs de connexion détectés

        %d tentatives de connexion infructueuses ont été détectées sur votre compte
        Strapontin, %s. Si ce n'est pas vous, changez votre mot de passe depuis vos
        paramètres et activez la double authentification si ce n'est pas déjà fait.
        """
            .formatted(tentatives, plage);

    try {
      if (!emailSender.envoyer(
          ctx.get(),
          email,
          ctx.get().expediteur(),
          "Échecs de connexion répétés sur votre compte",
          corps,
          texte)) {
        return false;
      }
      LOG.info(
          "Alerte échecs de connexion envoyée : emailHash={}", EmpreinteJournal.empreinteDe(email));
      return true;
    } catch (Exception e) {
      LOG.error(
          "Échec envoi alerte échecs de connexion : emailHash={}",
          EmpreinteJournal.empreinteDe(email),
          e);
      return false;
    }
  }

  /**
   * Nombre d'emails encore envoyables avant blocage par le quota Resend.
   * @return envois restants (jour et mois confondus)
   */
  public int envoisEmailRestants() {
    return emailSender.envoisRestants();
  }

  /**
   * Communique un incident, un email par compte (adresses jamais exposées).
   * @param destinataires adresses des comptes à prévenir
   * @param titre titre de la communication
   * @param message message rédigé par l'administrateur
   * @param changementMdpForce {@code true} si un nouveau mot de passe est exigé
   * @return nombre d'emails effectivement envoyés
   */
  // Envoi d'e-mail : l'échec est journalisé, l'appelant continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public int envoyerCommunicationIncident(
      final List<String> destinataires,
      final String titre,
      final String message,
      final boolean changementMdpForce) {
    Objects.requireNonNull(destinataires, "destinataires");
    final Optional<EmailSender.ContexteEmail> ctx = emailSender.obtenirContexte();
    if (ctx.isEmpty()) {
      LOG.warn("RESEND_API_KEY absent — communication d'incident non envoyée par email");
      return 0;
    }
    final String corps =
        EmailTemplatesSecurite.communicationIncident(
            titre, message, changementMdpForce, ctx.get().baseUrl());
    final String texte =
        changementMdpForce
            ? message
                + "\n\n"
                + EmailTemplatesSecurite.CONSIGNE_MOT_DE_PASSE_FORCE
                + "\n"
                + ctx.get().baseUrl()
                + "/forgot-password"
            : message;
    int envoyes = 0;
    for (final String destinataire : destinataires) {
      try {
        if (emailSender.envoyer(
            ctx.get(), destinataire, ctx.get().expediteur(), titre, corps, texte)) {
          envoyes++;
        }
      } catch (Exception e) {
        LOG.error(
            "Échec envoi communication d'incident : emailHash={}",
            EmpreinteJournal.empreinteDe(destinataire),
            e);
      }
    }
    LOG.info("communication d'incident envoyée par email : {}/{}", envoyes, destinataires.size());
    return envoyes;
  }

  /**
   * Prévient chaque compte qui perd ses appareils push après un renouvellement
   * des clés.
   * @param destinataires adresses des comptes concernés
   * @param motif raison du renouvellement
   * @return adresses auxquelles l'email est effectivement parti (les autres :
   *     quota atteint, envoi en échec ou service d'emails non configuré)
   */
  // Envoi d'e-mail : l'échec est journalisé, l'appelant continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public List<String> envoyerPushReinitialise(
      final List<String> destinataires, final String motif) {
    Objects.requireNonNull(destinataires, "destinataires");
    final Optional<EmailSender.ContexteEmail> ctx = emailSender.obtenirContexte();
    if (ctx.isEmpty()) {
      LOG.warn("RESEND_API_KEY absent — avertissement de renouvellement des clés VAPID non envoyé");
      return List.of();
    }
    final String titre = "Vos notifications push sont à réactiver";
    final String corps = EmailTemplatesSecurite.pushReinitialise(motif, ctx.get().baseUrl());
    final List<String> prevenus = new ArrayList<>();
    for (final String destinataire : destinataires) {
      try {
        if (emailSender.envoyer(
            ctx.get(), destinataire, ctx.get().expediteur(), titre, corps, titre)) {
          prevenus.add(destinataire);
        }
      } catch (Exception e) {
        LOG.error(
            "Échec envoi renouvellement VAPID : emailHash={}",
            EmpreinteJournal.empreinteDe(destinataire),
            e);
      }
    }
    LOG.info(
        "renouvellement VAPID signalé par email : {}/{}", prevenus.size(), destinataires.size());
    return prevenus;
  }
}
