/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.email;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class DatesAlerteTest {

  @Test
  void depuisHorodatageBackup_valide_donneUneDateLisible() {
    assertEquals(
        "1 décembre 2026 à 03 h 15", DatesAlerte.depuisHorodatageBackup("20261201_031502"));
  }

  @Test
  void depuisHorodatageBackup_absentOuInvalide_donneDateInconnue() {
    assertEquals(DatesAlerte.INCONNUE, DatesAlerte.depuisHorodatageBackup(null));
    assertEquals(DatesAlerte.INCONNUE, DatesAlerte.depuisHorodatageBackup(" "));
    assertEquals(DatesAlerte.INCONNUE, DatesAlerte.depuisHorodatageBackup("n'importe quoi"));
  }

  @Test
  void depuisInstantIso_utc_donneLHeureDeParis() {
    assertEquals(
        "1 décembre 2026 à 03 h 15", DatesAlerte.depuisInstantIso("2026-12-01T02:15:04.123456Z"));
    assertEquals("1 juillet 2026 à 04 h 15", DatesAlerte.depuisInstantIso("2026-07-01T02:15:04Z"));
  }

  @Test
  void depuisInstantIso_absentOuInvalide_donneDateInconnue() {
    assertEquals(DatesAlerte.INCONNUE, DatesAlerte.depuisInstantIso(null));
    assertEquals(DatesAlerte.INCONNUE, DatesAlerte.depuisInstantIso("hier"));
  }
}
