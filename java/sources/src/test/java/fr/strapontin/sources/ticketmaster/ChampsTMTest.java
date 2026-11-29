/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.ticketmaster;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import org.junit.jupiter.api.Test;

class ChampsTMTest {

  @Test
  void entier_champPresent_retourneLaValeur() {
    assertEquals(12, ChampsTM.entier(Map.of("totalElements", 12), "totalElements", 0));
  }

  @Test
  void entier_champAbsent_retourneLaValeurParDefaut() {
    assertEquals(6, ChampsTM.entier(Map.of("number", 0), "totalPages", 6));
  }

  @Test
  void entier_pageAbsente_retourneLaValeurParDefaut() {
    assertEquals(6, ChampsTM.entier(null, "totalPages", 6));
  }

  @Test
  void entier_champNonNumerique_retourneLaValeurParDefaut() {
    assertEquals(0, ChampsTM.entier(Map.of("totalElements", "beaucoup"), "totalElements", 0));
  }

  @Test
  void entete_valeurIllisible_retourneZero() {
    assertEquals(0L, ChampsTM.entete("illimite", "Rate-Limit"));
  }

  @Test
  void entete_valeurNumerique_retourneLaValeur() {
    assertEquals(4999L, ChampsTM.entete(" 4999 ", "Rate-Limit-Available"));
  }

  @Test
  void entete_valeurAbsente_retourneZero() {
    assertEquals(0L, ChampsTM.entete(null, "Rate-Limit-Reset"));
  }
}
