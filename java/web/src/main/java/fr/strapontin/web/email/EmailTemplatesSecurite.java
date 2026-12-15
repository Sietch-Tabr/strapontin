/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.email;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Corps HTML des alertes de sécurité envoyées à l'utilisateur lui-même
 * — extrait d'{@link EmailTemplates} (helpers partagés).
 * @since 3.0.0
 * @author Kwaite
 */
final class EmailTemplatesSecurite {

  /* package-private : repris dans le texte brut de l'email d'incident. */
  static final String CONSIGNE_MOT_DE_PASSE_FORCE =
      "Par précaution, toutes vos sessions ont été fermées. Pour vous reconnecter, définissez un"
          + " nouveau mot de passe avec « Mot de passe oublié » : un lien vous est envoyé par email.";

  private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
  private static final DateTimeFormatter JOUR_HEURE =
      DateTimeFormatter.ofPattern("d MMMM yyyy 'à' HH 'h' mm", Locale.FRENCH).withZone(PARIS);
  private static final DateTimeFormatter HEURE =
      DateTimeFormatter.ofPattern("HH 'h' mm", Locale.FRENCH).withZone(PARIS);

  private EmailTemplatesSecurite() {}

  /**
   * Notification de verrouillage de compte par un administrateur.
   *
   * @param baseUrl l'URL publique de base de l'application
   * @return le HTML de l'email de notification
   */
  /* package-private : appelé par EmailServiceSecurite (même package). */
  static String compteVerrouille(final String baseUrl) {
    final String corps =
        """
        <p style="color: %s; margin: 0 0 24px">
          Un administrateur a verrouillé votre compte et révoqué toutes vos sessions actives.
          Vous ne pouvez plus vous connecter tant que le compte n'est pas déverrouillé.
        </p>
        <p style="color: %s; font-size: 13px; margin-top: 24px">
          Contactez l'administrateur pour en connaître la raison et demander le déverrouillage.
        </p>
        """
            .formatted(EmailTemplates.C_TEXTE, EmailTemplates.C_MUTE);
    return EmailTemplates.envelopper("Votre compte a été verrouillé", corps, baseUrl);
  }

  /**
   * Rappel de l'identifiant de connexion à son titulaire.
   *
   * @param identifiant l'identifiant de connexion du compte
   * @param baseUrl l'URL publique de base de l'application
   * @return le HTML de l'email de rappel
   */
  /* package-private : appelé par EmailServiceSecurite (même package). */
  static String identifiantOublie(final String identifiant, final String baseUrl) {
    final String corps =
        """
        <p style="color: %s; margin: 0 0 24px">
          Vous avez demandé à retrouver votre identifiant de connexion :
        </p>
        <p style="color: %s; font-size: 20px; font-weight: bold; margin: 0 0 24px">%s</p>
        %s
        <p style="color: %s; font-size: 13px; margin-top: 24px">
          Si vous n'êtes pas à l'origine de cette demande, ignorez cet email.
        </p>
        """
            .formatted(
                EmailTemplates.C_TEXTE,
                EmailTemplates.C_TEXTE,
                EmailTemplates.e(identifiant),
                EmailTemplates.bouton(baseUrl + "/login", "Me connecter →"),
                EmailTemplates.C_MUTE);
    return EmailTemplates.envelopper("Votre identifiant", corps, baseUrl);
  }

  /**
   * @param instant moment à décrire
   * @return la date et l'heure de Paris, lisibles dans un e-mail
   */
  /* package-private : appelé par EmailServiceSecurite (même package). */
  static String quand(final Instant instant) {
    return JOUR_HEURE.format(instant);
  }

  /**
   * @param fin fin de la plage
   * @param minutes durée de la plage
   * @return la plage horaire de Paris, par exemple « entre 14 h 05 et 14 h 20 »
   */
  /* package-private : appelé par EmailServiceSecurite (même package). */
  static String plage(final Instant fin, final int minutes) {
    return "entre " + HEURE.format(fin.minusSeconds(minutes * 60L)) + " et " + HEURE.format(fin);
  }

  /**
   * Alerte de connexion depuis un appareil jamais vu.
   *
   * @param userAgent l'en-tête {@code User-Agent} du nouvel appareil
   * @param quand date et heure de la connexion, déjà formatées
   * @param baseUrl l'URL publique de base de l'application
   * @return le HTML de l'email d'alerte
   */
  /* package-private : appelé par EmailServiceSecurite (même package). */
  static String alerteNouvelAppareil(
      final String nomAppareil, final String userAgent, final String quand, final String baseUrl) {
    final String brut = userAgent == null || userAgent.isBlank() ? "User-Agent absent" : userAgent;
    final String corps =
        """
        <p style="color: %s; margin: 0 0 24px">
          Une connexion depuis un appareil jamais vu a été détectée sur votre compte, le %s :
        </p>
        <p style="color: %s; font-size: 16px; font-weight: bold; margin: 0 0 4px">%s</p>
        <p style="color: %s; font-size: 11px; font-family: monospace; margin: 0 0 24px">%s</p>
        <p style="color: %s; font-size: 13px; margin-top: 24px">
          Si c'est vous, ignorez cet email. Sinon, changez immédiatement votre mot de passe
          depuis vos paramètres.
        </p>
        """
            .formatted(
                EmailTemplates.C_TEXTE,
                EmailTemplates.e(quand),
                EmailTemplates.C_TEXTE,
                EmailTemplates.e(nomAppareil),
                EmailTemplates.C_MUTE,
                EmailTemplates.e(brut),
                EmailTemplates.C_MUTE);
    return EmailTemplates.envelopper("Nouvelle connexion détectée", corps, baseUrl);
  }

  /**
   * Alerte d'échecs de connexion consécutifs sur un compte.
   *
   * @param tentatives nombre d'échecs ayant déclenché l'alerte
   * @param plage plage horaire des échecs, déjà formatée
   * @param baseUrl l'URL publique de base de l'application
   * @return le HTML de l'email d'alerte
   */
  /* package-private : appelé par EmailServiceSecurite (même package). */
  static String alerteEchecsConnexion(
      final int tentatives, final String plage, final String baseUrl) {
    final String corps =
        """
        <p style="color: %s; margin: 0 0 24px">
          %d tentatives de connexion infructueuses ont été détectées sur votre compte, %s.
        </p>
        <p style="color: %s; font-size: 13px; margin-top: 24px">
          Si ce n'est pas vous, changez votre mot de passe depuis vos paramètres et activez
          la double authentification si ce n'est pas déjà fait.
        </p>
        """
            .formatted(
                EmailTemplates.C_TEXTE, tentatives, EmailTemplates.e(plage), EmailTemplates.C_MUTE);
    return EmailTemplates.envelopper("Échecs de connexion répétés", corps, baseUrl);
  }

  /**
   * Communication d'un incident de sécurité à un utilisateur.
   * @param titre titre de la communication
   * @param message message de l'administrateur (texte brut)
   * @param changementMdpForce {@code true} si un nouveau mot de passe est exigé
   * @param baseUrl l'URL publique de base de l'application
   * @return le HTML de l'email
   */
  /* package-private : appelé par EmailServiceSecurite (même package). */
  static String communicationIncident(
      final String titre,
      final String message,
      final boolean changementMdpForce,
      final String baseUrl) {
    final String consigne = changementMdpForce ? CONSIGNE_MOT_DE_PASSE_FORCE : "";
    final String bouton =
        changementMdpForce
            ? "<p style=\"margin-top: 24px\">"
                + EmailTemplates.bouton(
                    baseUrl + "/forgot-password", "Définir un nouveau mot de passe →")
                + "</p>"
            : "";
    final String corps =
        """
        <p style="color: %s; margin: 0 0 24px; white-space: pre-line">%s</p>
        <p style="color: %s; font-size: 13px; margin-top: 24px">%s</p>
        %s
        """
            .formatted(
                EmailTemplates.C_TEXTE,
                EmailTemplates.e(message),
                EmailTemplates.C_MUTE,
                EmailTemplates.e(consigne),
                bouton);
    return EmailTemplates.envelopper(titre, corps, baseUrl);
  }

  /**
   * Prévient un utilisateur que ses appareils push ont tous été retirés après le
   * renouvellement des clés de l'application, et lui dit comment les réactiver.
   * @param motif raison du renouvellement, saisie par l'administrateur
   * @param baseUrl adresse publique de l'application
   * @return le corps HTML de l'email
   */
  /* package-private : appelé par EmailServiceSecurite (même package). */
  static String pushReinitialise(final String motif, final String baseUrl) {
    final String corps =
        """
        <p style="color: %s; margin: 0 0 16px">Les notifications push de votre compte ont été
        désactivées sur tous vos appareils : les clés de l'application ont été renouvelées.</p>
        <p style="color: %s; margin: 0 0 16px">Motif : %s</p>
        <p style="color: %s; margin: 0 0 16px">Pour les réactiver, ouvrez Strapontin sur chacun de
        vos appareils, puis Paramètres, Notifications, « Activer sur cet appareil ».</p>
        """
            .formatted(
                EmailTemplates.C_TEXTE,
                EmailTemplates.C_TEXTE,
                EmailTemplates.e(motif),
                EmailTemplates.C_TEXTE);
    return EmailTemplates.envelopper("Vos notifications push sont à réactiver", corps, baseUrl);
  }
}
