/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.sites;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.strapontin.core.ConcertBrut;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Tests de {@link SitePlaceminute} sur la page de la salle du Kilowatt relevée le 15/12/2026 et sur
 * des pages construites pour les cas que la page réelle ne contient pas.
 *
 * @since 3.2.6
 * @author Kwaite
 */
class SitePlaceminuteTest {

  private final List<ConcertBrut> concerts =
      SitePlaceminute.extraire(FixturesSites.lire("placeminute-kilowatt.html"));

  @Test
  void extraire_pageReelle_neGardeQueLesEvenementsMusicaux() {
    assertEquals(5, concerts.size());
    assertTrue(concerts.stream().noneMatch(c -> c.artiste().contains("Nouvel An")));
  }

  @Test
  void extraire_evenement_donneTitreDateHeureEtAdresseDeLEvenement() {
    final ConcertBrut concert =
        concerts.stream()
            .filter(c -> c.artiste().startsWith("BRAIN DAMAGE"))
            .findFirst()
            .orElseThrow();

    assertEquals("2027-01-29", concert.date());
    assertEquals("19:00", concert.heure());
    assertEquals(
        "https://www.placeminute.com/event/reggae-dub/brain-damage-x-sir-jean-youthie,49780.html",
        concert.url());
  }

  @Test
  void extraire_titreEnMajusculesEtEntitesHtml_estMisEnFormeEtDecode() {
    assertTrue(concerts.stream().anyMatch(c -> c.artiste().equals("HK - \"Le coeur au vent\"")));
  }

  @Test
  void extraire_pageReelle_lieLaSalleLueSurLaCarteAuMemeIdentifiantQueLAncienSite() {
    for (final ConcertBrut concert : concerts) {
      assertEquals("Le Kilowatt", concert.salle());
      assertEquals("Vitry-sur-Seine", concert.ville());
      assertEquals("94", concert.dept());
      assertEquals("site_salle:placeminute:le kilowatt", concert.salleSourceId());
    }
  }

  @Test
  void extraire_pageSansEvenement_donneUneListeVide() {
    assertTrue(
        SitePlaceminute.extraire("<html><body><h1>Le Kilowatt</h1></body></html>").isEmpty());
  }

  private static String carte(
      final String adresse, final String categorie, final String quand, final String salle) {
    return "<div class=\"card\"><a href=\""
        + adresse
        + "\" class=\"card-infos\"><h5 class=\"card-title\">TEST</h5></a>"
        + (categorie == null ? "" : "<span class=\"card-category\">" + categorie + "</span>")
        + "<p class=\"card-text\">"
        + quand
        + "<br /><span class=\"card-place\"><a href=\"/place/x,1.html\">"
        + salle
        + "</a>&nbsp;\n/ Paris (75)</span></p></div>";
  }

  private static String page(final String... cartes) {
    return "<section id=\"events-list\">" + String.join("", cartes) + "</section>";
  }

  private static String pageConcert(final String adresse, final String quand) {
    return page(carte(adresse, "Festival &amp; Concert - Rock", quand, "Le Trabendo"));
  }

  @Test
  void extraire_autreSalle_sappuieSurLaCarteSansCodePropreALaSalle() {
    final List<ConcertBrut> extraits =
        SitePlaceminute.extraire(pageConcert("/event/x,1.html", "Le 29/01/2027 à 19:00"));

    assertEquals(1, extraits.size());
    assertEquals("Le Trabendo", extraits.getFirst().salle());
    assertEquals("Paris", extraits.getFirst().ville());
    assertEquals("75", extraits.getFirst().dept());
    assertEquals("site_salle:placeminute:le trabendo", extraits.getFirst().salleSourceId());
  }

  @Test
  void extraire_codePostalDeLaPage_estCelDeLaSalle() {
    final String adresse =
        "<h2>Adresse</h2><p>18 rue des Fusillés 94400 Vitry-Sur-Seine</p>"
            + pageConcert("/event/x,1.html", "Le 29/01/2027 à 19:00");

    assertEquals("94400", SitePlaceminute.extraire(adresse).getFirst().position().codePostal());
  }

  @Test
  void extraire_ficheDUneAutreSalleQueCelleDeLaPage_neRecoitPasSonCodePostal() {
    final String adresse =
        "<h1>Autre salle</h1><h2>Adresse</h2><p>18 rue des Fusillés 94400 Vitry-Sur-Seine</p>"
            + pageConcert("/event/x,1.html", "Le 29/01/2027 à 19:00");

    assertNull(SitePlaceminute.extraire(adresse).getFirst().position().codePostal());
  }

  @Test
  void extraire_categorieQuiNEstPasUnConcert_neEstPasPubliee() {
    for (final String categorie :
        List.of("Soirée - Nouvel an", "Théâtre - Humour", "Théâtre - Jeune public / Enfants")) {
      assertTrue(
          SitePlaceminute.extraire(
                  page(carte("/event/x,1.html", categorie, "Le 29/01/2027 à 19:00", "Salle")))
              .isEmpty(),
          categorie);
    }
  }

  @Test
  void extraire_categorieDeConcertDeToutStyle_estPubliee() {
    for (final String categorie :
        List.of(
            "Festival &amp; Concert - Reggae / Dub",
            "Festival &amp; Concert - Classique",
            "Festival &amp; Concert")) {
      assertEquals(
          1,
          SitePlaceminute.extraire(
                  page(carte("/event/x,1.html", categorie, "Le 29/01/2027 à 19:00", "Salle")))
              .size(),
          categorie);
    }
  }

  @Test
  void extraire_categorieAbsente_neEstPasPubliee() {
    assertTrue(
        SitePlaceminute.extraire(
                page(carte("/event/x,1.html", null, "Le 29/01/2027 à 19:00", "Salle")))
            .isEmpty());
  }

  @Test
  void extraire_plageDeDates_neEstPasPublieeCommeUnConcertUnique() {
    assertTrue(
        SitePlaceminute.extraire(
                pageConcert("/event/x,1.html", "Du 19/12/2026 au 02/01/2027 à 20:00"))
            .isEmpty());
  }

  @Test
  void extraire_heureInvalide_gardeLeConcertSansHeure() {
    final List<ConcertBrut> extraits =
        SitePlaceminute.extraire(pageConcert("/event/x,1.html", "Le 29/01/2027 à 99:99"));

    assertEquals(1, extraits.size());
    assertNull(extraits.getFirst().heure());
  }

  @Test
  void extraire_adresseQuiChangeDHote_ignoreLEvenement() {
    assertTrue(
        SitePlaceminute.extraire(pageConcert("@hote-externe/x", "Le 29/01/2027 à 19:00"))
            .isEmpty());
    assertTrue(
        SitePlaceminute.extraire(pageConcert("//hote-externe/x", "Le 29/01/2027 à 19:00"))
            .isEmpty());
  }

  @Test
  void extraire_pageDUneAutreSalle_donneSesConcertsSansCodePropreACetteSalle() {
    final List<ConcertBrut> metaphone =
        SitePlaceminute.extraire(FixturesSites.lire("placeminute-metaphone.html"));

    assertEquals(11, metaphone.size());
    for (final ConcertBrut concert : metaphone) {
      assertEquals("Le Métaphone", concert.salle());
      assertEquals("Oignies", concert.ville());
      assertEquals("62", concert.dept());
      assertEquals("site_salle:placeminute:le metaphone", concert.salleSourceId());
    }
  }

  @Test
  void extraire_pageDontLesConcertsSontDesPlagesDeDates_donneUneListeVide() {
    assertTrue(
        SitePlaceminute.extraire(FixturesSites.lire("placeminute-saint-germain.html")).isEmpty());
  }

  @Test
  void extraire_danseRangeeSousFestivalEtConcert_neEstPasPubliee() {
    assertTrue(
        SitePlaceminute.extraire(
                page(
                    carte(
                        "/event/x,1.html",
                        "Festival &amp; Concert - Danse",
                        "Le 29/01/2027 à 19:00",
                        "Salle")))
            .isEmpty());
  }

  @Test
  void lireProgrammation_litChaquePageDeSalleDeLaListe() {
    final List<String> lues = new ArrayList<>();
    final SitePlaceminute site =
        new SitePlaceminute(
            new ClientSiteSalle() {
              @Override
              public String lire(final String adresse) {
                lues.add(adresse);
                return "<html></html>";
              }
            });

    site.lireProgrammation();

    assertEquals(SitePlaceminute.PAGES_SALLES, lues);
    assertEquals("placeminute", site.identifiantSite());
    assertEquals("site-placeminute", site.nom());
    assertTrue(
        SitePlaceminute.PAGES_SALLES.contains(
            "https://www.placeminute.com/place/val-de-marne/le-kilowatt,7482.html"));
  }
}
