/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.eventim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.strapontin.core.ConcertBrut;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Détection d'un pass de plusieurs jours : début à minuit, fin un autre jour. */
class MapeurProduitEventimPassTest {

  private static Map<String, Object> produit(final String debut, final String fin) {
    return Map.of(
        "name",
        "Kyo - Billet 2 Jour",
        "link",
        "https://www.eventim.fr/event/kyo-22417874",
        "attractions",
        List.of(Map.of("name", "Kyo"), Map.of("name", "Bardix")),
        "typeAttributes",
        Map.of(
            "liveEntertainment",
            Map.of(
                "startDate",
                debut,
                "endDate",
                fin,
                "location",
                Map.of("name", "Parc", "city", "Paris", "postalCode", "75006"))));
  }

  @Test
  void mapper_debutAMinuitFinUnAutreJour_estUnPassADateAConfirmer() {
    final ConcertBrut concert =
        MapeurProduitEventim.mapper(
            produit("2098-05-15T00:00:00+02:00", "2098-05-16T23:59:00+02:00"), "Kyo", null);

    assertEquals("2098-05-16", concert.finDePass());
    assertTrue(concert.dateAConfirmer());
    assertEquals("2098-05-15", concert.date());
  }

  @Test
  void mapper_soireeFinissantApresMinuit_nEstPasUnPass() {
    final ConcertBrut concert =
        MapeurProduitEventim.mapper(
            produit("2098-05-15T22:00:00+02:00", "2098-05-16T02:00:00+02:00"), "Kyo", null);

    assertNull(concert.finDePass());
    assertFalse(concert.dateAConfirmer());
  }

  @Test
  void mapper_soireeAMinuitPileFinissantAuPetitMatin_nEstPasUnPass() {
    final ConcertBrut concert =
        MapeurProduitEventim.mapper(
            produit("2098-05-15T00:00:00+02:00", "2098-05-16T04:00:00+02:00"), "Kyo", null);

    assertNull(concert.finDePass());
    assertFalse(concert.dateAConfirmer());
  }

  @Test
  void mapper_heureDeFinIllisible_gardeLeConcertSansLeRejeter() {
    final ConcertBrut concert =
        MapeurProduitEventim.mapper(
            produit("2098-05-15T00:00:00+02:00", "2098-05-16Tzz:00:00+02:00"), "Kyo", null);

    assertEquals("2098-05-16", concert.finDePass());
    assertTrue(concert.dateAConfirmer());
  }

  @Test
  void mapper_finAuPetitMatinDeuxJoursApres_estUnPass() {
    final ConcertBrut concert =
        MapeurProduitEventim.mapper(
            produit("2098-05-15T00:00:00+02:00", "2098-05-17T04:00:00+02:00"), "Kyo", null);

    assertEquals("2098-05-17", concert.finDePass());
    assertTrue(concert.dateAConfirmer());
  }

  @Test
  void mapper_finLeLendemainAMidi_estUnPass() {
    final ConcertBrut concert =
        MapeurProduitEventim.mapper(
            produit("2098-05-15T00:00:00+02:00", "2098-05-16T12:00:00+02:00"), "Kyo", null);

    assertEquals("2098-05-16", concert.finDePass());
  }

  @Test
  void mapper_finLeLendemainAOnzeHeures_nEstPasUnPass() {
    final ConcertBrut concert =
        MapeurProduitEventim.mapper(
            produit("2098-05-15T00:00:00+02:00", "2098-05-16T11:00:00+02:00"), "Kyo", null);

    assertNull(concert.finDePass());
  }

  @Test
  void mapper_billetUnJourSansFin_nEstPasUnPass() {
    final ConcertBrut concert =
        MapeurProduitEventim.mapper(
            produit("2098-05-16T16:00:00+02:00", "2098-05-16T16:00:00+02:00"), "Kyo", null);

    assertFalse(concert.dateAConfirmer());
  }

  @Test
  void mapper_debutAMinuitMemeJourDeFin_nEstPasUnPass() {
    final ConcertBrut concert =
        MapeurProduitEventim.mapper(
            produit("2098-05-16T00:00:00+02:00", "2098-05-16T23:00:00+02:00"), "Kyo", null);

    assertFalse(concert.dateAConfirmer());
  }
}
