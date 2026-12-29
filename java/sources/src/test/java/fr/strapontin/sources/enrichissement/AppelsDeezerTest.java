/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.enrichissement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.match.MockRestRequestMatchers;
import org.springframework.web.client.RestClient;

/** Cadence et refus de débit communs à tous les appels Deezer du worker. */
class AppelsDeezerTest {

  private static final String REFUS =
      "{\"error\":{\"type\":\"Exception\",\"message\":\"Quota limit exceeded\",\"code\":4}}";

  private static RestClient clientRepondant(final int appels, final String corps) {
    final RestClient.Builder builder = RestClient.builder();
    MockRestServiceServer.bindTo(builder)
        .build()
        .expect(ExpectedCount.times(appels), MockRestRequestMatchers.anything())
        .andRespond(withSuccess(corps, MediaType.APPLICATION_JSON));
    return builder.build();
  }

  @Test
  void lire_appelsSuccessifs_respecteLaLimiteDeDebit() {
    final RestClient client = clientRepondant(6, "{\"data\":[]}");

    final long debut = System.nanoTime();
    for (int i = 0; i < 6; i++) {
      AppelsDeezer.lire(client, "https://api.deezer.com/artist/{id}", "27");
    }

    // 50 requêtes par 5 secondes : cinq écarts d'au moins 100 ms.
    assertTrue(System.nanoTime() - debut >= 500_000_000L);
  }

  @Test
  void lire_debitDepasse_leveUneErreur() {
    final RestClient client = clientRepondant(1, REFUS);

    assertThrows(
        IllegalStateException.class,
        () -> AppelsDeezer.lire(client, "https://api.deezer.com/artist/{id}", "27"));
  }

  @Test
  void enrichirLot_debitDepasse_compteUneErreur() {
    final DeezerArtisteSource source = new DeezerArtisteSource(clientRepondant(1, REFUS));

    source.enrichirLot(
        List.of(new ArtisteAEnrichir(UUID.randomUUID(), "Artiste", "artiste", null, "27")));

    assertEquals(1, source.preleverBilan().erreursHttp());
  }
}
