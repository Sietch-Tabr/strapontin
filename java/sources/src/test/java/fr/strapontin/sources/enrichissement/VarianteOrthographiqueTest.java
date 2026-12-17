/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.enrichissement;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class VarianteOrthographiqueTest {

  @ParameterizedTest
  @CsvSource({
    "daft punk,daft punk",
    "jean jass,jeanjass",
    "gauvin sers,gauvain sers",
    "dunia batma,dounia batma",
    "gauvain sers,gauvin sers",
    "the weeknd,weeknd",
    "les negresses vertes,negresses vertes",
    "l amour,amour"
  })
  void estVariante_memeNomOuFauteDeFrappe_retourneVrai(final String nom, final String candidat) {
    assertTrue(VarianteOrthographique.estVariante(nom, candidat));
  }

  @ParameterizedTest
  @CsvSource({
    "abba gold,ebba gold",
    "julien santini,julia santini",
    "u2 experience,lux experience",
    "monolord,jon lord",
    "the brooks,the kooks",
    "sara correia,sara carreira",
    "muse,muses",
    "pink,pinks",
    "abba gold,abba silver",
    "dunia batma,dounia batmas"
  })
  void estVariante_autreArtiste_retourneFaux(final String nom, final String candidat) {
    assertFalse(VarianteOrthographique.estVariante(nom, candidat));
  }

  @Test
  void estVariante_nomNul_leveUneException() {
    assertThrows(NullPointerException.class, () -> VarianteOrthographique.estVariante(null, "a"));
    assertThrows(NullPointerException.class, () -> VarianteOrthographique.estVariante("a", null));
  }
}
