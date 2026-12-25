/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.email;

import fr.strapontin.core.EmpreinteJournal;
import fr.strapontin.web.config.ConfigService;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Service d'email transactionnel via Resend (détail :
 * CLAUDE.md, section Resend).
 * @since 2.0.0
 * @author Kwaite
 */
@Service
public class EmailService {

  private static final Logger LOG = LoggerFactory.getLogger(EmailService.class);

  /** Réponse commune quand un e-mail attendu ne peut pas partir. */
  public static final String MESSAGE_ENVOI_INDISPONIBLE =
      "L'envoi d'e-mails est momentanément indisponible. Réessayez demain.";

  private final ConfigService configService;
  private final EmailSender emailSender;

  /* package-private : instancié uniquement par Spring (même package). */
  EmailService(final ConfigService configService, final EmailSender emailSender) {
    this.configService = configService;
    this.emailSender = emailSender;
  }

  /**
   * Envoie un email d'invitation à un nouvel utilisateur.
   *
   * @param email l'adresse email du destinataire
   * @param lienReset le lien de création de compte (valable 7 jours)
   * @return {@code false} si l'e-mail n'est pas parti
   */
  // Envoi d'e-mail : l'échec est journalisé, l'appelant continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public boolean envoyerInvitation(final String email, final String lienReset) {
    final Optional<EmailSender.ContexteEmail> ctx = emailSender.obtenirContexte();
    if (ctx.isEmpty()) {
      LOG.warn("RESEND_API_KEY absent — email invitation non envoyé");
      return false;
    }

    final String corps = EmailTemplates.invitation(lienReset, ctx.get().baseUrl());

    final String texte =
        """
        Bienvenue sur Strapontin

        Vous avez été invité à rejoindre Strapontin. Cliquez sur le lien
        ci-dessous pour créer votre compte en choisissant votre identifiant et
        votre mot de passe (lien valable 7 jours) :

        %s
        """
            .formatted(lienReset);

    try {
      if (!emailSender.envoyer(
          ctx.get(),
          email,
          ctx.get().expediteur(),
          "Votre invitation à créer un compte",
          corps,
          texte)) {
        return false;
      }
      LOG.info("Invitation envoyée : emailHash={}", EmpreinteJournal.empreinteDe(email));
      return true;
    } catch (Exception e) {
      LOG.error("Échec envoi invitation : emailHash={}", EmpreinteJournal.empreinteDe(email), e);
      return false;
    }
  }

  /**
   * Envoie un email de réinitialisation de mot de passe.
   *
   * @param email l'adresse email du destinataire
   * @param lienReset le lien de réinitialisation (valable 1 heure)
   * @return {@code false} si l'e-mail n'est pas parti
   */
  // Envoi d'e-mail : l'échec est journalisé, l'appelant continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public boolean envoyerResetMotDePasse(final String email, final String lienReset) {
    final Optional<EmailSender.ContexteEmail> ctx = emailSender.obtenirContexte();
    if (ctx.isEmpty()) {
      LOG.warn("RESEND_API_KEY absent — email reset non envoyé");
      return false;
    }

    final String corps = EmailTemplates.resetMotDePasse(lienReset, ctx.get().baseUrl());

    final String texte =
        """
        Réinitialisation du mot de passe

        Cliquez sur ce lien pour réinitialiser votre mot de passe (valable 1 heure) :

        %s

        Si vous n'êtes pas à l'origine de cette demande, ignorez cet email.
        """
            .formatted(lienReset);

    try {
      if (!emailSender.envoyer(
          ctx.get(),
          email,
          ctx.get().expediteur(),
          "Réinitialisation de votre mot de passe",
          corps,
          texte)) {
        return false;
      }
      LOG.info("Email reset MDP envoyé : emailHash={}", EmpreinteJournal.empreinteDe(email));
      return true;
    } catch (Exception e) {
      LOG.error("Échec envoi reset MDP : emailHash={}", EmpreinteJournal.empreinteDe(email), e);
      return false;
    }
  }

  /**
   * Notifie un utilisateur que sa 2FA a été réinitialisée par un admin.
   *
   * @param email l'adresse de l'utilisateur concerné
   */
  // Envoi d'e-mail : l'échec est journalisé, l'appelant continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public void envoyer2faReinitialisee(final String email) {
    final Optional<EmailSender.ContexteEmail> ctx = emailSender.obtenirContexte();
    if (ctx.isEmpty()) {
      LOG.warn("RESEND_API_KEY absent — email reset 2FA non envoyé");
      return;
    }

    final String corps = EmailTemplates.reinitialisation2fa(ctx.get().baseUrl());

    final String texte =
        """
        Votre double authentification a été réinitialisée

        Un administrateur a réinitialisé la double authentification de votre compte.
        Vous pouvez vous reconnecter sans code, puis la reconfigurer depuis vos paramètres :

        %s/parametres/totp

        Si vous n'êtes pas à l'origine de cette action, contactez l'administrateur.
        """
            .formatted(ctx.get().baseUrl());

    try {
      if (!emailSender.envoyer(
          ctx.get(),
          email,
          ctx.get().expediteur(),
          "Votre double authentification a été réinitialisée",
          corps,
          texte)) {
        return;
      }
      LOG.info("Email reset 2FA envoyé : emailHash={}", EmpreinteJournal.empreinteDe(email));
    } catch (Exception e) {
      LOG.error("Échec envoi reset 2FA : emailHash={}", EmpreinteJournal.empreinteDe(email), e);
    }
  }

  /**
   * Envoie un email de confirmation de changement d'adresse email.
   *
   * @param email le nouvel email destinataire
   * @param lien le lien de confirmation (valable 24 heures)
   * @return {@code false} si l'e-mail n'est pas parti
   */
  // Envoi d'e-mail : l'échec est journalisé, l'appelant continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public boolean envoyerConfirmationEmail(final String email, final String lien) {
    final Optional<EmailSender.ContexteEmail> ctx = emailSender.obtenirContexte();
    if (ctx.isEmpty()) {
      LOG.warn("RESEND_API_KEY absent — confirmation email non envoyée");
      return false;
    }

    final String corps = EmailTemplates.confirmationEmail(lien, ctx.get().baseUrl());

    final String texte =
        """
        Confirmation de votre nouvelle adresse email

        Cliquez sur ce lien pour valider votre nouvelle adresse (valable 24 heures) :

        %s

        Si vous n'êtes pas à l'origine de cette demande, ignorez cet email.
        """
            .formatted(lien);

    try {
      if (!emailSender.envoyer(
          ctx.get(),
          email,
          ctx.get().expediteur(),
          "Confirmez votre nouvelle adresse email",
          corps,
          texte)) {
        return false;
      }
      LOG.info("Confirmation email envoyée : emailHash={}", EmpreinteJournal.empreinteDe(email));
      return true;
    } catch (Exception e) {
      LOG.error(
          "Échec envoi confirmation email : emailHash={}", EmpreinteJournal.empreinteDe(email), e);
      return false;
    }
  }

  /**
   * @return {@code true} si le quota d'envoi du jour ou du mois est épuisé
   */
  public boolean quotaEpuise() {
    return emailSender.quotaEpuise();
  }

  /**
   * Indique si le service email est disponible (clé Resend configurée).
   *
   * @return {@code true} si {@code RESEND_API_KEY} est présent en configuration
   */
  public boolean estDisponible() {
    return configService.lireConfig("RESEND_API_KEY").isPresent();
  }

  /**
   * Signalement d'une salle manquante par un utilisateur,
   * champs auto-descriptifs (nullable sauf nom/emailUtilisateur).
   */
  public record SignalementSalleManquante(
      String nom, String ville, String urlSite, String commentaire, String emailUtilisateur) {}

  /**
   * Envoie un signalement salle manquante à l'admin, puis une
   * confirmation à l'utilisateur.
   * @param signalement le signalement à envoyer
   * @return {@code false} si le signalement n'est pas parti
   */
  public boolean envoyerSignalementSalleManquante(final SignalementSalleManquante signalement) {
    Objects.requireNonNull(signalement, "signalement");
    final String nom = signalement.nom();
    final String ville = signalement.ville();
    final String urlSite = signalement.urlSite();
    final String commentaire = signalement.commentaire();
    final String emailUtilisateur = signalement.emailUtilisateur();
    final Optional<EmailSender.ContexteEmail> ctx = emailSender.obtenirContexte();
    if (ctx.isEmpty()) {
      LOG.warn("RESEND_API_KEY absent — signalement salle manquante non envoyé");
      return false;
    }

    final String corpsAdmin =
        EmailTemplates.signalementSalleManquante(
            nom, ville, urlSite, commentaire, emailUtilisateur, ctx.get().baseUrl());
    final String texteAdmin =
        "Salle manquante signalée par %s%nNom : %s%nVille : %s%nSite : %s%n%n%s"
            .formatted(emailUtilisateur, nom, ville, urlSite, commentaire);
    if (!envoyerSignalementAdmin(ctx.get(), emailUtilisateur, nom, corpsAdmin, texteAdmin)) {
      return false;
    }

    final String corpsUser = EmailTemplates.confirmationSignalementSalle(nom, ctx.get().baseUrl());
    final String texteUser =
        "Votre signalement pour « %s » a été transmis à l'administrateur.".formatted(nom);
    envoyerConfirmationSignalement(ctx.get(), emailUtilisateur, corpsUser, texteUser);
    return true;
  }

  /**
   * Extrait pour rester sous la limite de 50 lignes/méthode — comportement
   * inchangé, uniquement déplacé hors de envoyerSignalementSalleManquante.
   * Envoi d'e-mail : l'échec est journalisé, l'appelant continue.
   */
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private boolean envoyerSignalementAdmin(
      final EmailSender.ContexteEmail ctx,
      final String emailUtilisateur,
      final String nom,
      final String corpsAdmin,
      final String texteAdmin) {
    try {
      if (!emailSender.envoyer(
          ctx,
          ctx.expediteur(),
          emailUtilisateur,
          "[Strapontin] Salle manquante — " + nom,
          corpsAdmin,
          texteAdmin)) {
        return false;
      }
      LOG.info(
          "Signalement salle manquante envoyé par : emailHash={}",
          EmpreinteJournal.empreinteDe(emailUtilisateur));
      return true;
    } catch (Exception e) {
      LOG.error("Échec envoi signalement salle manquante", e);
      return false;
    }
  }

  // Envoi d'e-mail : l'échec est journalisé, l'appelant continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private void envoyerConfirmationSignalement(
      final EmailSender.ContexteEmail ctx,
      final String emailUtilisateur,
      final String corpsUser,
      final String texteUser) {
    try {
      if (!emailSender.envoyer(
          ctx,
          emailUtilisateur,
          ctx.expediteur(),
          "Votre signalement a été transmis",
          corpsUser,
          texteUser)) {
        return;
      }
      LOG.info(
          "Confirmation signalement salle envoyée : emailHash={}",
          EmpreinteJournal.empreinteDe(emailUtilisateur));
    } catch (Exception e) {
      LOG.error(
          "Échec envoi confirmation signalement salle : emailHash={}",
          EmpreinteJournal.empreinteDe(emailUtilisateur),
          e);
    }
  }

  /**
   * Envoie un signalement d'utilisateur à l'adresse de contact.
   *
   * @param type le type ({@code bug}, {@code suggestion}, {@code question})
   * @param message le message
   * @param expediteurEmail l'email de l'expéditeur
   * @return {@code false} si le signalement n'est pas parti
   */
  // Envoi d'e-mail : l'échec est journalisé, l'appelant continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public boolean envoyerSignalement(
      final String type, final String message, final String expediteurEmail) {
    final Optional<EmailSender.ContexteEmail> ctx = emailSender.obtenirContexte();
    if (ctx.isEmpty()) {
      LOG.warn("RESEND_API_KEY absent — signalement non envoyé");
      return false;
    }

    final String typeLabel =
        switch (type) {
          case "bug" -> "Bug";
          case "suggestion" -> "Amélioration";
          case "question" -> "Question";
          default -> type;
        };

    final String corps =
        EmailTemplates.signalement(typeLabel, expediteurEmail, message, ctx.get().baseUrl());

    final String texte =
        "Signalement — %s%n%nEmail : %s%n%n%s".formatted(typeLabel, expediteurEmail, message);

    try {
      if (!emailSender.envoyer(
          ctx.get(),
          ctx.get().expediteur(),
          expediteurEmail,
          "[Strapontin] Signalement — %s".formatted(typeLabel),
          corps,
          texte)) {
        return false;
      }
      LOG.info("Signalement envoyé : emailHash={}", EmpreinteJournal.empreinteDe(expediteurEmail));
      return true;
    } catch (Exception e) {
      LOG.error("Échec envoi signalement", e);
      return false;
    }
  }
}
