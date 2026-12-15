/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.strapontin.worker.notification.EmailCompteTemplate.Courrier;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class EmailCompteTemplateTest {

  private static final String BASE = "https://strapontin.exemple.fr";
  private static final LocalDate LIMITE = LocalDate.of(2026, 12, 22);

  private static List<Courrier> tous() {
    return List.of(
        EmailCompteTemplate.nouvelleVersion("3.2.3", BASE),
        EmailCompteTemplate.avertissementCanalPerdu(BASE, "abonnement expiré"),
        EmailCompteTemplate.avertissementPushJamaisActive(BASE),
        EmailCompteTemplate.relanceInactivite(LIMITE, BASE),
        EmailCompteTemplate.relanceInvitation(BASE + "/setup?token=abc", LIMITE, BASE));
  }

  @Test
  void texte_chaqueCourrier_reprendConstatConsigneEtLienDuBouton() {
    for (final Courrier courrier : tous()) {
      final String texte = courrier.texte(BASE);

      assertTrue(texte.startsWith(courrier.sujet()), courrier.sujet());
      assertTrue(texte.contains(courrier.constat()), courrier.sujet());
      assertTrue(texte.contains(courrier.consigne()), courrier.sujet());
      assertTrue(texte.contains(courrier.libelleBouton() + " : " + courrier.lien()), texte);
      assertTrue(texte.contains("Gérer mes préférences : " + BASE + "/parametres"), texte);
    }
  }

  @Test
  void html_chaqueCourrier_porteLeLienLesDeuxParagraphesEtLePiedDePageCommun() {
    for (final Courrier courrier : tous()) {
      final String html = courrier.html(BASE);

      assertTrue(html.contains("href=\"" + courrier.lien().replace("&", "&amp;") + "\""), html);
      assertTrue(html.contains(courrier.libelleBouton()), html);
      assertTrue(html.contains(BASE + "/parametres\" style=\"color:#aaa\">Gérer mes préférences"));
      assertFalse(html.contains("%s"), html);
    }
  }

  @Test
  void relanceInactivite_compteInactif_donneLaDateLimiteAbsolue() {
    final Courrier courrier = EmailCompteTemplate.relanceInactivite(LIMITE, BASE);

    assertTrue(courrier.consigne().contains("avant le 22 décembre 2026 inclus"));
  }

  @Test
  void relanceInvitation_invitationEnAttente_texteBrutPorteLeLienDActivation() {
    final String lien = BASE + "/setup?token=abc";

    assertTrue(
        EmailCompteTemplate.relanceInvitation(lien, LIMITE, BASE)
            .texte(BASE)
            .contains("Activer mon compte : " + lien));
  }

  @Test
  void avertissementCanalPerdu_causeContenantDuHtml_causeEchappeeDansLHtmlEtBruteDansLeTexte() {
    final Courrier courrier = EmailCompteTemplate.avertissementCanalPerdu(BASE, "a & b");

    assertTrue(courrier.html(BASE).contains("a &amp; b"));
    assertTrue(courrier.texte(BASE).contains("a & b"));
  }

  @Test
  void sujets_emailsUtilisateur_neCommencentPasParLeNomDeLApplication() {
    for (final Courrier courrier : tous()) {
      assertFalse(courrier.sujet().startsWith("Strapontin —"), courrier.sujet());
    }
    assertEquals(
        "Vos notifications push sont arrêtées",
        EmailCompteTemplate.avertissementCanalPerdu(BASE, null).sujet());
  }
}
