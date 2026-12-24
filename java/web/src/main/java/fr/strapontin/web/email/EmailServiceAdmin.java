/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.email;

import fr.strapontin.core.EmpreinteJournal;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Emails transactionnels déclenchés par une action d'admin
 * (suppression compte, changement de rôle, test config) —
 * extrait d'{@link EmailService}.
 * @since 2.9.1
 * @author Kwaite
 */
@Service
public class EmailServiceAdmin {

  private static final Logger LOG = LoggerFactory.getLogger(EmailServiceAdmin.class);

  private final EmailSender emailSender;

  /**
   * @param emailSender infrastructure d'envoi Resend partagée
   */
  /* package-private : instancié uniquement par Spring (même package). */
  EmailServiceAdmin(final EmailSender emailSender) {
    this.emailSender = emailSender;
  }

  /**
   * Notifie un utilisateur de la suppression de son compte par un
   * administrateur.
   *
   * @param email l'adresse de l'utilisateur supprimé
   */
  // Envoi d'e-mail : l'échec est journalisé, l'appelant continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public void envoyerSuppressionCompte(final String email) {
    final Optional<EmailSender.ContexteEmail> ctx = emailSender.obtenirContexte();
    if (ctx.isEmpty()) {
      LOG.warn("RESEND_API_KEY absent — email suppression compte non envoyé");
      return;
    }

    final String corps = EmailTemplates.suppressionCompte(ctx.get().baseUrl());

    final String texte =
        """
        Votre compte Strapontin a été supprimé

        Votre compte Strapontin a été supprimé par un administrateur.
        Vos données ont été effacées.

        Si vous pensez qu'il s'agit d'une erreur, répondez à cet email.
        """;

    try {
      if (!emailSender.envoyer(
          ctx.get(), email, ctx.get().expediteur(), "Votre compte a été supprimé", corps, texte)) {
        return;
      }
      LOG.info(
          "Email suppression compte envoyé : emailHash={}", EmpreinteJournal.empreinteDe(email));
    } catch (Exception e) {
      LOG.error(
          "Échec envoi suppression compte : emailHash={}", EmpreinteJournal.empreinteDe(email), e);
    }
  }

  /**
   * Envoie un email de test pour vérifier la configuration Resend.
   *
   * @param emailAdmin l'adresse email de l'administrateur destinataire
   * @return {@code true} si l'email a été envoyé avec succès
   */
  // Envoi d'e-mail : l'échec est journalisé, l'appelant continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public boolean envoyerEmailTest(final String emailAdmin) {
    final Optional<EmailSender.ContexteEmail> ctx = emailSender.obtenirContexte();
    if (ctx.isEmpty()) {
      LOG.warn("RESEND_API_KEY absent — email de test non envoyé");
      return false;
    }
    try {
      if (!emailSender.envoyer(
          ctx.get(),
          emailAdmin,
          ctx.get().expediteur(),
          "Strapontin : test de configuration de l'email",
          EmailTemplates.emailTest(ctx.get().baseUrl()),
          "Test de configuration email Strapontin. Si vous recevez cet email, la configuration"
              + " Resend est correcte.")) {
        return false;
      }
      LOG.info("Email de test envoyé : emailHash={}", EmpreinteJournal.empreinteDe(emailAdmin));
      return true;
    } catch (Exception e) {
      LOG.error(
          "Échec envoi email de test : emailHash={}", EmpreinteJournal.empreinteDe(emailAdmin), e);
      return false;
    }
  }

  /**
   * Notifie un utilisateur qu'il a été promu au rôle administrateur.
   *
   * @param email l'adresse de l'utilisateur promu
   */
  // Envoi d'e-mail : l'échec est journalisé, l'appelant continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public void envoyerPromotionAdmin(final String email) {
    final Optional<EmailSender.ContexteEmail> ctx = emailSender.obtenirContexte();
    if (ctx.isEmpty()) {
      LOG.warn("RESEND_API_KEY absent — email promotion admin non envoyé");
      return;
    }

    final String corps = EmailTemplates.promotionAdmin(ctx.get().baseUrl());

    final String texte =
        """
        Vous êtes maintenant administrateur Strapontin

        Votre compte a été promu au rôle administrateur.
        Accédez au panneau d'administration : %s/admin
        """
            .formatted(ctx.get().baseUrl());

    try {
      if (!emailSender.envoyer(
          ctx.get(),
          email,
          ctx.get().expediteur(),
          "Vous êtes maintenant administrateur",
          corps,
          texte)) {
        return;
      }
      LOG.info("Email promotion admin envoyé : emailHash={}", EmpreinteJournal.empreinteDe(email));
    } catch (Exception e) {
      LOG.error(
          "Échec envoi email promotion admin : emailHash={}",
          EmpreinteJournal.empreinteDe(email),
          e);
    }
  }

  /**
   * Envoie un préavis de révocation du rôle administrateur (délai de 7 jours).
   *
   * @param email l'adresse de l'administrateur concerné
   * @param dateEffective la date effective de révocation formatée (ex. "22 juin
   *     2026")
   * @return {@code false} si le préavis n'est pas parti
   */
  // Envoi d'e-mail : l'échec est journalisé, l'appelant continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public boolean envoyerPreavisRevocationAdmin(final String email, final String dateEffective) {
    final Optional<EmailSender.ContexteEmail> ctx = emailSender.obtenirContexte();
    if (ctx.isEmpty()) {
      LOG.warn("RESEND_API_KEY absent — email préavis révocation admin non envoyé");
      return false;
    }

    final String corps = EmailTemplates.preavisRevocationAdmin(dateEffective, ctx.get().baseUrl());

    final String texte =
        """
        Votre accès administrateur sera supprimé le %s

        Votre accès administrateur Strapontin sera supprimé le %s.
        Si vous pensez qu'il s'agit d'une erreur, contactez un autre administrateur.
        """
            .formatted(dateEffective, dateEffective);

    try {
      if (!emailSender.envoyer(
          ctx.get(),
          email,
          ctx.get().expediteur(),
          "Votre accès administrateur sera supprimé le " + dateEffective,
          corps,
          texte)) {
        return false;
      }
      LOG.info(
          "Email préavis révocation admin envoyé : emailHash={}",
          EmpreinteJournal.empreinteDe(email));
      return true;
    } catch (Exception e) {
      LOG.error(
          "Échec envoi préavis révocation admin : emailHash={}",
          EmpreinteJournal.empreinteDe(email),
          e);
      return false;
    }
  }
}
