/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.email;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class EmailTemplatesTest {

  // ---- e() — échappement HTML ----

  @Test
  void e_null_retourneChainVide() {
    assertThat(EmailTemplates.e(null)).isEmpty();
  }

  @Test
  void e_caracteresSpeciaux_sontEchappes() {
    assertThat(EmailTemplates.e("<script>alert('xss' & \"ok\")"))
        .isEqualTo("&lt;script&gt;alert(&#39;xss&#39; &amp; &quot;ok&quot;)");
  }

  @Test
  void e_chaineNormale_passeSansModification() {
    assertThat(EmailTemplates.e("Strapontin 2026")).isEqualTo("Strapontin 2026");
  }

  // ---- invitation() ----

  @Test
  void invitation_lienFourni_contientLienEtBouton() {
    final String html = EmailTemplates.invitation("https://exemple.fr/reset/abc", "https://app.fr");
    assertThat(html).contains("href=\"https://exemple.fr/reset/abc\"");
    assertThat(html).contains("Créer mon compte");
    assertThat(html).contains("identifiant");
    assertThat(html).contains("Vous avez été invité à rejoindre Strapontin");
    assertThat(html).doesNotContain("compte a été créé");
    assertThat(html).contains("https://app.fr/parametres");
    assertThat(html).contains("color: #111");
  }

  // ---- resetMotDePasse() ----

  @Test
  void resetMotDePasse_lienFourni_contientLienReset() {
    final String html =
        EmailTemplates.resetMotDePasse("https://exemple.fr/reset/xyz", "https://app.fr");
    assertThat(html).contains("href=\"https://exemple.fr/reset/xyz\"");
    assertThat(html).contains("Réinitialiser mon mot de passe");
    assertThat(html).contains("1 heure");
  }

  // ---- confirmationEmail() ----

  @Test
  void confirmationEmail_lienFourni_contientLienEtMessage() {
    final String html =
        EmailTemplates.confirmationEmail("https://exemple.fr/confirm/abc", "https://app.fr");
    assertThat(html).contains("href=\"https://exemple.fr/confirm/abc\"");
    assertThat(html).contains("Confirmer ma nouvelle adresse");
    assertThat(html).contains("24 heures");
  }

  // ---- signalement() ----

  @Test
  void signalement_signalementComplet_contientToutesLesDonnees() {
    final String html =
        EmailTemplates.signalement(
            "Bug", "alice@exemple.fr", "Le bouton ne fonctionne pas.", "https://app.fr");
    assertThat(html).contains("alice@exemple.fr");
    assertThat(html).contains("Le bouton ne fonctionne pas.");
    assertThat(html).contains("Signalement — Bug");
  }

  @Test
  void signalement_messageAvecBalises_estEchappe() {
    final String html =
        EmailTemplates.signalement(
            "Bug", "bob@ex.fr", "<b>injection</b> & 'test'", "https://app.fr");
    assertThat(html).contains("&lt;b&gt;injection&lt;/b&gt; &amp; &#39;test&#39;");
    assertThat(html).doesNotContain("<b>injection</b>");
  }

  // ---- alerteBackup() ----

  @Test
  void alerteBackup_avecHorodatage_afficheLaDate() {
    final String html = EmailTemplatesAlertes.alerteBackup("20260605_020000", "", "https://app.fr");
    assertThat(html).contains("Démarré le 5 juin 2026 à 02 h 00.");
    assertThat(html).doesNotContain("indisponible");
    assertThat(html).contains("color: #c00");
  }

  @Test
  void alerteBackup_sansHorodatage_afficheFallback() {
    final String html = EmailTemplatesAlertes.alerteBackup("", null, "https://app.fr");
    assertThat(html).contains("Date de démarrage indisponible");
  }

  @Test
  void alerteBackup_avecRaison_afficheBlocMonospace() {
    final String html =
        EmailTemplatesAlertes.alerteBackup("20260605_020000", "pg_dump: fatal", "https://app.fr");
    assertThat(html).contains("pg_dump: fatal");
    assertThat(html).contains("border-left: 3px solid #c00");
  }

  @Test
  void alerteBackup_sansRaison_omitBlocMonospace() {
    final String html = EmailTemplatesAlertes.alerteBackup("20260605_020000", "", "https://app.fr");
    assertThat(html).doesNotContain("border-left: 3px solid #c00");
  }

  // ---- alerteIntegrite() ----

  @Test
  void alerteIntegrite_detailFourni_afficheLeDetailEtTitreRouge() {
    final String html =
        EmailTemplatesAlertes.alerteIntegrite("web.jar : md5 modifié", "https://app.fr");
    assertThat(html).contains("web.jar : md5 modifié");
    assertThat(html).contains("color: #c00");
  }

  @Test
  void alerteIntegrite_detailAvecCaracteresSpeciaux_estEchappe() {
    final String html =
        EmailTemplatesAlertes.alerteIntegrite("<script>alert(1)</script>", "https://app.fr");
    assertThat(html).doesNotContain("<script>alert(1)</script>");
  }

  // ---- alerteBounce() ----

  @Test
  void alerteBounce_adresseEnRebond_contientEmailEtCta() {
    final String html = EmailTemplatesAlertes.alerteBounce("user@exemple.fr", "https://app.fr");
    assertThat(html).contains("user@exemple.fr");
    assertThat(html).contains("l&#39;administration");
    assertThat(html).contains("color: #c00");
  }

  @Test
  void alerteBounce_emailAvecCaracteresSpeciaux_estEchappe() {
    final String html = EmailTemplatesAlertes.alerteBounce("<test>@exemple.fr", "https://app.fr");
    assertThat(html).contains("&lt;test&gt;@exemple.fr");
  }

  // ---- alerteWorker() ----

  @Test
  void alerteWorker_detailFourni_contientDetailEtCta() {
    final String html =
        EmailTemplatesAlertes.alerteWorker(
            "Dernière tâche terminée le 5 juin 2026 à 02 h 00.", 3, "https://app.fr");
    assertThat(html).contains("Dernière tâche terminée");
    assertThat(html).contains("depuis plus de 3 heures");
    assertThat(html).contains("l&#39;administration");
    assertThat(html).contains("color: #c00");
  }

  // ---- alerteLogsAdmin() ----

  @Test
  void alerteLogsAdmin_plusieursEntrees_afficheToutesLesEntreesEtLeCompte() {
    final List<fr.strapontin.web.admin.LogAdminService.EntreeLogAdmin> erreurs =
        List.of(
            new fr.strapontin.web.admin.LogAdminService.EntreeLogAdmin(
                1L, 1751500000000L, "error", "worker", "échec purger:logs-admin", null),
            new fr.strapontin.web.admin.LogAdminService.EntreeLogAdmin(
                2L,
                1751500100000L,
                "error",
                "reconciliation-nocturne",
                "conflit wikidataId",
                null));

    final String html = EmailTemplatesAlertes.alerteLogsAdmin(erreurs, "https://app.fr");

    assertThat(html).contains("2 nouvelle(s) entrée(s)");
    assertThat(html).contains("échec purger:logs-admin");
    assertThat(html).contains("conflit wikidataId");
    assertThat(html).contains("worker");
    assertThat(html).contains("reconciliation-nocturne");
    assertThat(html).contains("color: #c00");
  }

  @Test
  void alerteLogsAdmin_messageAvecBalises_estEchappe() {
    final List<fr.strapontin.web.admin.LogAdminService.EntreeLogAdmin> erreurs =
        List.of(
            new fr.strapontin.web.admin.LogAdminService.EntreeLogAdmin(
                1L, 1751500000000L, "error", "worker", "<script>alert(1)</script>", null));

    final String html = EmailTemplatesAlertes.alerteLogsAdmin(erreurs, "https://app.fr");

    assertThat(html).doesNotContain("<script>");
  }

  // ---- signalementSalleManquante() ----

  @Test
  void signalementSalleManquante_signalementComplet_contientToutesLesDonnees() {
    final String html =
        EmailTemplates.signalementSalleManquante(
            "La Cigale",
            "Paris 75018",
            "https://lacigale.fr",
            "Grande salle de concert",
            "user@exemple.fr",
            "https://app.fr");
    assertThat(html).contains("La Cigale");
    assertThat(html).contains("Paris 75018");
    assertThat(html).contains("https://lacigale.fr");
    assertThat(html).contains("Grande salle de concert");
    assertThat(html).contains("user@exemple.fr");
    assertThat(html).contains("Salle manquante signalée");
  }

  @Test
  void signalementSalleManquante_champsVides_afficheTiret() {
    final String html =
        EmailTemplates.signalementSalleManquante(
            "Ma Salle", "", "", "", "user@ex.fr", "https://app.fr");
    assertThat(html).doesNotContain("pre-wrap");
    final long nbTirets = html.chars().filter(c -> c == '—').count();
    assertThat(nbTirets).isEqualTo(3);
  }

  @Test
  void signalementSalleManquante_nomAvecBalises_estEchappe() {
    final String html =
        EmailTemplates.signalementSalleManquante(
            "<script>alert(1)</script>", "", "", "", "u@ex.fr", "https://app.fr");
    assertThat(html).contains("&lt;script&gt;");
    assertThat(html).doesNotContain("<script>");
  }

  // ---- confirmationSignalementSalle() ----

  @Test
  void confirmationSignalementSalle_salleSignalee_contientNomEtMessage() {
    final String html = EmailTemplates.confirmationSignalementSalle("La Cigale", "https://app.fr");
    assertThat(html).contains("La Cigale");
    assertThat(html).contains("transmis");
    assertThat(html).contains("Votre signalement a été transmis");
  }

  @Test
  void confirmationSignalementSalle_nomAvecBalises_estEchappe() {
    final String html =
        EmailTemplates.confirmationSignalementSalle("<b>Salle</b>", "https://app.fr");
    assertThat(html).contains("&lt;b&gt;Salle&lt;/b&gt;");
    assertThat(html).doesNotContain("<b>Salle</b>");
  }

  // ---- Structure commune ----

  @Test
  void gabarits_tousLesEmails_contiennentLienGererPreferences() {
    final String baseUrl = "https://app.fr";
    assertThat(EmailTemplates.invitation("https://reset", baseUrl))
        .contains(baseUrl + "/parametres");
    assertThat(EmailTemplates.resetMotDePasse("https://reset", baseUrl))
        .contains(baseUrl + "/parametres");
    assertThat(EmailTemplatesAlertes.alerteBackup("ts", "raison", baseUrl))
        .contains(baseUrl + "/parametres");
    assertThat(EmailTemplatesAlertes.alerteIntegrite("detail", baseUrl))
        .contains(baseUrl + "/parametres");
  }

  @Test
  void gabarits_emailsAlerte_ontTitreRouge() {
    assertThat(EmailTemplatesAlertes.alerteBackup("ts", "", "https://app.fr"))
        .contains("color: #c00");
    assertThat(EmailTemplatesAlertes.alerteIntegrite("detail", "https://app.fr"))
        .contains("color: #c00");
    assertThat(EmailTemplatesAlertes.alerteBounce("x@y.fr", "https://app.fr"))
        .contains("color: #c00");
    assertThat(EmailTemplatesAlertes.alerteWorker("detail", 3, "https://app.fr"))
        .contains("color: #c00");
  }

  @Test
  void gabarits_emailsNormaux_ontTitreNoir() {
    assertThat(EmailTemplates.invitation("https://reset", "https://app.fr"))
        .contains("color: #111");
    assertThat(EmailTemplates.resetMotDePasse("https://reset", "https://app.fr"))
        .contains("color: #111");
    assertThat(EmailTemplates.confirmationEmail("https://confirm", "https://app.fr"))
        .contains("color: #111");
  }

  @Test
  void alerteBounce_adresseEnRebond_nommeLOngletEtLAction() {
    assertThat(EmailTemplatesAlertes.alerteBounce("x@y.fr", "https://app.fr"))
        .contains("onglet Utilisateurs")
        .contains("corrigez l'adresse");
  }

  @Test
  void alerteQuotaResend_limiteAtteinte_nommeLaLimiteCeQuiEstSuspenduEtLEcheance() {
    final String html =
        EmailTemplatesAlertes.alerteQuotaResend(85, 100, 200, 3000, "https://app.fr");

    assertThat(html).contains("celle du jour");
    assertThat(html).contains("tous les emails");
    assertThat(html).contains("minuit UTC");
    assertThat(html).contains("1er du mois suivant");
  }

  @Test
  void alerteQuotaResend_limiteDuMois_nommeLeMois() {
    assertThat(EmailTemplatesAlertes.alerteQuotaResend(10, 100, 2500, 3000, "https://app.fr"))
        .contains("celle du mois");
  }

  @Test
  void communicationIncident_motDePasseForce_expliqueEtPorteLeBouton() {
    final String html =
        EmailTemplatesSecurite.communicationIncident("Titre", "Message", true, "https://app.fr");

    assertThat(html).contains("toutes vos sessions ont été fermées");
    assertThat(html).contains("href=\"https://app.fr/forgot-password\"");
  }

  @Test
  void communicationIncident_sansMotDePasseForce_neContientNiConsigneNiBouton() {
    final String html =
        EmailTemplatesSecurite.communicationIncident("Titre", "Message", false, "https://app.fr");

    assertThat(html).doesNotContain("forgot-password").doesNotContain("sessions ont été fermées");
  }
}
