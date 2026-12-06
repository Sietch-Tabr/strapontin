/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.notification;

import fr.strapontin.core.UtilitairesChaine;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Courriers liés au compte (relances avant purge, perte du dernier canal de
 * notification) : chacun tient en deux courts paragraphes, ce qui s'est passé
 * puis ce qu'il faut faire, en HTML et en texte brut équivalent.
 * @since 3.0.0
 * @author Kwaite
 */
final class EmailCompteTemplate {

  private static final DateTimeFormatter DATE_LIMITE =
      DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.FRENCH);

  private static final String LIBELLE_NOTIFICATIONS = "Gérer mes notifications";
  private static final String ANCRE_NOTIFICATIONS = "/parametres#notifications";

  private static final String GABARIT =
      """
      <!DOCTYPE html>
      <html lang="fr">
      <head><meta charset="utf-8"><title>%s</title></head>
      <body style="font-family:system-ui,sans-serif;background:#f9f9f9;margin:0;padding:32px 16px">
      <div style="max-width:520px;margin:0 auto;background:#fff;border-radius:8px;padding:32px;border:1px solid #e5e5e5">
      <h2 style="font-size:20px;font-weight:600;color:#111;margin:0 0 8px">%s</h2>
      <p style="color:#555;font-size:14px;margin:0 0 12px">%s</p>
      <p style="color:#555;font-size:14px;margin:0 0 24px">%s</p>
      <p style="margin-top:24px">
        <a href="%s"
           style="display:inline-block;background:#111;color:#fff;text-decoration:none;padding:10px 20px;border-radius:6px;font-size:14px;font-weight:500">
          %s →
        </a>
      </p>
      </div>
      <p style="text-align:center;color:#aaa;font-size:12px;margin-top:24px">
        Strapontin — <a href="%s/parametres" style="color:#aaa">Gérer mes préférences</a>
      </p>
      </body>
      </html>
      """;

  private EmailCompteTemplate() {}

  /**
   * Un courrier de compte.
   * @param sujet sujet de l'e-mail, titre du corps
   * @param constat ce qui s'est passé, en texte brut
   * @param consigne ce qu'il faut faire, en texte brut
   * @param lien adresse du bouton
   * @param libelleBouton verbe du bouton
   */
  /* package-private : produit par les gabarits, envoyé par EmailCompteService. */
  record Courrier(
      String sujet, String constat, String consigne, String lien, String libelleBouton) {

    /**
     * @param baseUrl adresse publique de l'application
     * @return le corps HTML
     */
    /* package-private : appelé par EmailCompteService (même package). */
    String html(final String baseUrl) {
      return GABARIT.formatted(
          UtilitairesChaine.echapperHtml(sujet),
          UtilitairesChaine.echapperHtml(sujet),
          UtilitairesChaine.echapperHtml(constat),
          UtilitairesChaine.echapperHtml(consigne),
          UtilitairesChaine.echapperHtml(lien),
          UtilitairesChaine.echapperHtml(libelleBouton),
          baseUrl);
    }

    /**
     * @param baseUrl adresse publique de l'application
     * @return le texte brut équivalent, lien du bouton compris
     */
    /* package-private : appelé par EmailCompteService (même package). */
    String texte(final String baseUrl) {
      return sujet
          + "\n\n"
          + constat
          + "\n\n"
          + consigne
          + "\n\n"
          + libelleBouton
          + " : "
          + lien
          + "\n\nGérer mes préférences : "
          + baseUrl
          + "/parametres\n";
    }
  }

  /* package-private : appelé par EmailCompteService (même package). */
  static Courrier nouvelleVersion(final String version, final String baseUrl) {
    return new Courrier(
        "Strapontin a une nouvelle version",
        "La version "
            + version
            + " de Strapontin est disponible. Vous recevez ce message parce que vous avez demandé"
            + " à être prévenu des nouvelles versions et qu'aucun appareil n'est abonné aux"
            + " notifications push.",
        "Découvrez ce qui a changé. Vous ne le recevrez qu'une fois pour cette version, et vous"
            + " pouvez changer ce choix dans vos paramètres.",
        baseUrl + "/changelog",
        "Voir les nouveautés");
  }

  /* package-private : appelé par EmailCompteService (même package). */
  static Courrier avertissementCanalPerdu(final String baseUrl, final String cause) {
    return new Courrier(
        "Vos notifications push sont arrêtées",
        constatCanalPerdu(cause),
        consigneCanalPerdu(),
        baseUrl + ANCRE_NOTIFICATIONS,
        LIBELLE_NOTIFICATIONS);
  }

  // Texte repris tel quel dans le digest quand le même compte en reçoit un.
  /* package-private : appelé par le digest (même package). */
  static String corpsCanalPerdu(final String cause) {
    return constatCanalPerdu(cause) + " " + consigneCanalPerdu();
  }

  private static String constatCanalPerdu(final String cause) {
    final String raison =
        cause != null && !cause.isBlank()
            ? "Le dernier appareil sur lequel vous receviez les notifications push a été retiré : "
                + cause
                + "."
            : "Le dernier appareil sur lequel vous receviez les notifications push ne les accepte"
                + " plus.";
    return raison
        + " Vos choix de notification push (artistes, salles) ont été décochés, car ils ne"
        + " peuvent plus servir sans appareil. Vos notifications par email, si vous les avez"
        + " activées, ne sont pas concernées.";
  }

  private static String consigneCanalPerdu() {
    return "Pour retrouver le push, ouvrez Strapontin sur votre appareil, autorisez les"
        + " notifications dans le navigateur, puis recochez dans vos paramètres les contenus"
        + " souhaités.";
  }

  /* package-private : appelé par EmailCompteService (même package). */
  static Courrier avertissementPushJamaisActive(final String baseUrl) {
    return new Courrier(
        "Vos notifications ne sont pas activées",
        "Vous avez choisi d'être prévenu par notification push, mais aucun appareil n'a jamais"
            + " été enregistré (autorisation refusée par le navigateur ou activation"
            + " interrompue), et l'email est désactivé : de nouveaux concerts de vos artistes et"
            + " salles vous attendent sans vous avoir été signalés.",
        "Ouvrez Strapontin sur votre appareil, autorisez les notifications puis réactivez-les"
            + " dans vos paramètres, ou activez l'email.",
        baseUrl + ANCRE_NOTIFICATIONS,
        LIBELLE_NOTIFICATIONS);
  }

  /* package-private : appelé par EmailCompteService (même package). */
  static Courrier relanceInactivite(final LocalDate dateLimite, final String baseUrl) {
    return new Courrier(
        "Votre compte va être supprimé pour inactivité",
        "Vous n'êtes pas connecté depuis plusieurs mois.",
        "Connectez-vous avant le "
            + DATE_LIMITE.format(dateLimite)
            + " inclus : passé cette date, votre compte et vos préférences seront définitivement"
            + " supprimés.",
        baseUrl,
        "Me reconnecter");
  }

  /* package-private : appelé par EmailCompteService (même package). */
  static Courrier relanceInvitation(
      final String lienActivation, final LocalDate dateLimite, final String baseUrl) {
    return new Courrier(
        "Votre invitation expire bientôt",
        "Vous avez été invité sur Strapontin mais votre compte n'a jamais été activé.",
        "Ce nouveau lien est valable jusqu'au "
            + DATE_LIMITE.format(dateLimite)
            + " inclus ; passé cette date, l'invitation sera annulée.",
        lienActivation,
        "Activer mon compte");
  }
}
