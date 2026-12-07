/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Observations absorbées d'un concert fusionné.
 *
 * @since 3.2.3
 * @author Kwaite
 */
class ConcertFusionneTest {

  private static ConcertBrut concert() {
    return ConcertBrut.nouveau()
        .artiste("Mika")
        .date("2027-06-01")
        .salle("Accor Arena")
        .source("ticketmaster")
        .construire();
  }

  @Test
  void avecObservationsDe_deuxConcerts_reunitSansDoublon() {
    final ObservationFusionnee commune = new ObservationFusionnee("eventim", "https://e/1", null);
    final ObservationFusionnee autre = new ObservationFusionnee("eventim", "https://e/2", "onsale");
    final ConcertFusionne garde = new ConcertFusionne(concert(), List.of(commune));
    final ConcertFusionne ecarte = new ConcertFusionne(concert(), List.of(commune, autre));

    assertEquals(List.of(commune, autre), garde.avecObservationsDe(ecarte).observationsAbsorbees());
  }

  @Test
  void seul_concertSansDoublon_neGardeAucuneObservation() {
    assertEquals(List.of(), ConcertFusionne.seul(concert()).observationsAbsorbees());
  }
}
