/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.sites;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.strapontin.core.ConcertBrut;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Tests de {@link SiteKilowatt} sur la page de la salle sur Placeminute relevée le 15/12/2026.
 *
 * @since 3.2.5
 * @author Kwaite
 */
class SiteKilowattTest {

  private final List<ConcertBrut> concerts =
      SiteKilowatt.extraire(FixturesSites.lire("kilowatt-placeminute.html"));

  @Test
  void extraire_pageReelle_donneLesSixEvenementsAVenir() {
    assertEquals(6, concerts.size());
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
    assertTrue(concerts.stream().anyMatch(c -> c.artiste().equals("Le Bal du Nouvel An !")));
    assertTrue(concerts.stream().anyMatch(c -> c.artiste().equals("HK - \"Le coeur au vent\"")));
  }

  @Test
  void extraire_chaqueEvenement_serattacheALaSalleDuSite() {
    for (final ConcertBrut concert : concerts) {
      assertEquals("Le Kilowatt", concert.salle());
      assertEquals("Vitry-sur-Seine", concert.ville());
      assertEquals("94", concert.dept());
      assertEquals("site_salle:kilowatt", concert.salleSourceId());
    }
  }

  @Test
  void extraire_pageSansEvenement_donneUneListeVide() {
    assertTrue(SiteKilowatt.extraire("<html><body><h1>Le Kilowatt</h1></body></html>").isEmpty());
  }
}
