/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.ticketmaster;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import fr.strapontin.core.ConcertBrut;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Mappage d'événements Ticketmaster réels du lieu Essaïon de Paris (relevés le 29/11/2026). */
class MapeurEvenementTMTest {

  private static Map<String, Object> lireFixture(final String nom) throws IOException {
    try (InputStream flux =
        MapeurEvenementTMTest.class.getResourceAsStream("/ticketmaster/" + nom)) {
      return JsonMapper.builder().build().readValue(flux, new TypeReference<>() {});
    }
  }

  @Test
  void mapper_evenementAvecAttraction_retourneLeConcert() throws IOException {
    final ConcertBrut concert =
        MapeurEvenementTM.mapper(lireFixture("evenement-avec-attraction.json"), null);

    assertNotNull(concert);
    assertEquals("2027-01-09", concert.date());
    assertEquals("La flûte enchantée", concert.artiste());
  }

  @Test
  void mapper_evenementSansAttractionNiRecherche_retourneNull() throws IOException {
    assertNull(MapeurEvenementTM.mapper(lireFixture("evenement-sans-attraction.json"), null));
  }
}
