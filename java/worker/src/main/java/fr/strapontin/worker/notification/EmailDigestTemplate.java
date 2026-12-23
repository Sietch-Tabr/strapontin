/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.notification;

import fr.strapontin.core.UtilitairesChaine;
import java.util.List;

/**
 * Construction du corps HTML de l'email de digest — extrait de
 * {@link NotificationDigestService}.
 * @since 2.9.1
 * @author Kwaite
 */
final class EmailDigestTemplate {

  private static final String GABARIT_CORPS_EMAIL =
      """
      <!DOCTYPE html>
      <html lang="fr">
      <head><meta charset="utf-8"><title>%s</title></head>
      <body style="font-family:system-ui,sans-serif;background:#f9f9f9;margin:0;padding:32px 16px">
      <div style="max-width:520px;margin:0 auto;background:#fff;border-radius:8px;padding:32px;border:1px solid #e5e5e5">
      <h2 style="font-size:20px;font-weight:600;color:#111;margin:0 0 8px">%s</h2>
      <p style="color:#555;font-size:14px;margin:0 0 24px">%s</p>
      <table style="border-collapse:collapse;width:100%%">
      %s
      </table>
      %s
      <p style="margin-top:24px">
        <a href="%s/spectacles"
           style="display:inline-block;background:#111;color:#fff;text-decoration:none;padding:10px 20px;border-radius:6px;font-size:14px;font-weight:500">
          Voir mes spectacles →
        </a>
      </p>
      </div>
      <p style="text-align:center;color:#aaa;font-size:12px;margin-top:24px">
        Strapontin — <a href="%s/parametres" style="color:#aaa">Gérer mes préférences</a>
      </p>
      </body>
      </html>
      """;

  private static final String SEPARATEUR = " · ";

  private EmailDigestTemplate() {}

  // Annulations d'un côté, annonces de l'autre ; des titres de section ne
  // servent que si le message mêle les deux.
  private record Repartition(
      List<NotificationDigestService.ConcertNotif> annulations,
      List<NotificationDigestService.ConcertNotif> annonces) {

    /* package-private : appelé par les constructions HTML et texte. */
    static Repartition repartir(final List<NotificationDigestService.ConcertNotif> concerts) {
      return new Repartition(
          concerts.stream().filter(CompositionMessage::estAnnulation).toList(),
          concerts.stream().filter(c -> !CompositionMessage.estAnnulation(c)).toList());
    }

    /* package-private : appelé par les constructions HTML et texte. */
    boolean avecSections() {
      return !annulations.isEmpty() && !annonces.isEmpty();
    }
  }

  /* package-private : appelé par NotificationEmailDigestService (même
   * package). */
  static String construireCorpsEmail(
      final String sujet,
      final List<NotificationDigestService.ConcertNotif> concerts,
      final String baseUrl,
      final String signalement) {
    final Repartition parts = Repartition.repartir(concerts);
    final List<NotificationDigestService.ConcertNotif> annulations = parts.annulations();
    final List<NotificationDigestService.ConcertNotif> annonces = parts.annonces();
    final boolean avecSections = parts.avecSections();
    final StringBuilder lignes = new StringBuilder();
    ajouterGroupe(lignes, annulations, avecSections ? "Annulations" : null);
    ajouterGroupe(lignes, annonces, avecSections ? "Nouveaux concerts" : null);
    return GABARIT_CORPS_EMAIL.formatted(
        e(sujet),
        e(sujet),
        CompositionMessage.introductionEmail(concerts),
        lignes,
        construireSectionCompte(signalement, baseUrl),
        baseUrl,
        baseUrl);
  }

  /* package-private : appelé par NotificationEmailDigestService (même
   * package). */
  static String construireTexteEmail(
      final String sujet,
      final List<NotificationDigestService.ConcertNotif> concerts,
      final String baseUrl,
      final String signalement) {
    final Repartition parts = Repartition.repartir(concerts);
    final List<NotificationDigestService.ConcertNotif> annulations = parts.annulations();
    final List<NotificationDigestService.ConcertNotif> annonces = parts.annonces();
    final boolean avecSections = parts.avecSections();
    final StringBuilder texte =
        new StringBuilder(sujet)
            .append("\n\n")
            .append(CompositionMessage.introductionEmail(concerts))
            .append('\n');
    ajouterGroupeTexte(texte, annulations, avecSections ? "ANNULATIONS" : null);
    ajouterGroupeTexte(texte, annonces, avecSections ? "NOUVEAUX CONCERTS" : null);
    if (signalement != null) {
      texte.append("\nVOTRE COMPTE\n").append(signalement).append('\n');
    }
    return texte
        .append("\nVoir mes spectacles : ")
        .append(baseUrl)
        .append("/spectacles\nGérer mes préférences : ")
        .append(baseUrl)
        .append("/parametres\n")
        .toString();
  }

  private static void ajouterGroupeTexte(
      final StringBuilder texte,
      final List<NotificationDigestService.ConcertNotif> groupe,
      final String titre) {
    if (groupe.isEmpty()) {
      return;
    }
    if (titre != null) {
      texte.append('\n').append(titre).append('\n');
    }
    for (final NotificationDigestService.ConcertNotif concert : groupe) {
      final String etiquette = CompositionMessage.etiquette(concert);
      texte
          .append('\n')
          .append(concert.artiste())
          .append("\n  ")
          .append(NotificationDigestService.formaterDate(concert.date()))
          .append(SEPARATEUR)
          .append(CompositionMessage.lieu(concert, SEPARATEUR))
          .append(SEPARATEUR)
          .append(CompositionMessage.motif(concert))
          .append(etiquette.isEmpty() ? "" : SEPARATEUR + etiquette)
          .append('\n');
      if (concert.url() != null) {
        texte.append("  Billets : ").append(concert.url()).append('\n');
      }
    }
  }

  // Section « Votre compte » : un signalement qui aurait sinon fait un second
  // message dans le même cycle.
  private static String construireSectionCompte(final String signalement, final String baseUrl) {
    if (signalement == null) {
      return "";
    }
    return """
    <h3 style="font-size:14px;font-weight:700;color:#111;text-transform:uppercase;margin:24px 0 6px">Votre compte</h3>
    <p style="color:#555;font-size:14px;margin:0 0 8px">%s</p>
    <p style="margin:0"><a href="%s/parametres#notifications" style="color:#111;font-size:13px">Gérer mes notifications →</a></p>
    """
        .formatted(e(signalement), baseUrl);
  }

  // Titre de section seulement quand le message mêle annulations et annonces.
  private static void ajouterGroupe(
      final StringBuilder lignes,
      final List<NotificationDigestService.ConcertNotif> groupe,
      final String titre) {
    if (groupe.isEmpty()) {
      return;
    }
    if (titre != null) {
      lignes.append(construireTitreSection(titre));
    }
    String artistePrecedent = null;
    for (final NotificationDigestService.ConcertNotif concert : groupe) {
      lignes.append(construireLigneConcertEmail(concert, artistePrecedent));
      artistePrecedent = concert.artisteNorm();
    }
  }

  private static String construireTitreSection(final String titre) {
    return """
    <tr>
      <td style="padding:16px 0 6px;font-size:13px;font-weight:700;color:#111;text-transform:uppercase">%s</td>
    </tr>
    """
        .formatted(titre);
  }

  /**
   * Rupture visuelle plus marquée qu'entre deux concerts d'un même artiste —
   * sans elle, un digest couvrant plusieurs artistes se lit comme une liste
   * continue.
   */
  private static String construireLigneConcertEmail(
      final NotificationDigestService.ConcertNotif concert, final String artistePrecedent) {
    final String lieu =
        e(CompositionMessage.lieu(concert, SEPARATEUR))
            + SEPARATEUR
            + CompositionMessage.motif(concert);
    final String lien =
        concert.url() != null
            ? " — <a href=\"%s\" style=\"color:#111;font-size:13px\">Billets →</a>"
                .formatted(e(concert.url()))
            : "";
    final String prevente =
        "presale".equals(concert.statut())
            ? " · <span style=\"color:#c026d3;font-weight:600\">Prévente</span>"
            : "";
    final String report =
        "rescheduled".equals(concert.statut())
            ? " · <span style=\"color:#b45309;font-weight:600\">Date reportée</span>"
            : "";
    final String dateAConfirmer =
        concert.dateAConfirmer()
            ? " · <span style=\"color:#b45309;font-weight:600\">"
                + CompositionMessage.ETIQUETTE_DATE_A_CONFIRMER
                + "</span>"
            : "";
    final String annulation = etiquetteAnnulation(concert.statut()) + dateAConfirmer;
    final String stylecel =
        artistePrecedent != null && !artistePrecedent.equals(concert.artisteNorm())
            ? "padding:16px 0 10px;border-top:2px solid #ddd;vertical-align:top"
            : "padding:10px 0;border-bottom:1px solid #f0f0f0;vertical-align:top";
    return """
    <tr>
      <td style="%s">
        <div style="font-weight:600;color:#111;font-size:14px">%s</div>
        <div style="color:#666;font-size:13px;margin-top:2px">%s%s%s%s</div>
        <div style="color:#999;font-size:12px;margin-top:2px">%s</div>
      </td>
    </tr>
    """
        .formatted(
            stylecel,
            e(concert.artiste()),
            NotificationDigestService.formaterDate(concert.date()),
            prevente,
            report + annulation,
            lien,
            lieu);
  }

  // Une annulation non confirmée le dit : la séance a disparu des billetteries
  // sans qu'aucune ne l'annonce annulée.
  private static String etiquetteAnnulation(final String statut) {
    if (StatutNotification.ANNULE.equals(statut)) {
      return " · <span style=\"color:#b91c1c;font-weight:600\">Annulé</span>";
    }
    if (StatutNotification.ANNULE_INCERTAIN.equals(statut)) {
      return " · <span style=\"color:#b91c1c;font-weight:600\">Annulation probable, à confirmer"
          + " auprès de la billetterie</span>";
    }
    return "";
  }

  /**
   * Nom volontairement court : appelé à de nombreuses reprises dans des lignes
   * de formatage HTML déjà denses (voir le gabarit ci-dessus) — un nom plus
   * long nuirait à leur lisibilité.
   */
  @SuppressWarnings("PMD.ShortMethodName")
  private static String e(final String valeur) {
    return UtilitairesChaine.echapperHtml(valeur);
  }
}
