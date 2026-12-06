/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class LectureBorneeTest {

  @Test
  void texte_corpsDansLaLimite_estLuEnEntier() {
    final byte[] octets = "bonjour é".getBytes(StandardCharsets.UTF_8);

    assertEquals("bonjour é", LectureBornee.texte(new ByteArrayInputStream(octets), octets.length));
  }

  @Test
  void texte_corpsUnOctetAuDessusDeLaLimite_leveUneErreur() {
    final byte[] octets = new byte[11];

    assertThrows(
        IllegalStateException.class,
        () -> LectureBornee.texte(new ByteArrayInputStream(octets), 10));
  }

  @Test
  void texte_fluxNul_donneUneChaineVide() {
    assertEquals("", LectureBornee.texte(null, 10));
  }
}
