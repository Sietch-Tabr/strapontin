/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

class SaisieJournalTest {

  @Test
  void neutraliser_retoursALaLigne_sontRemplacesParDesEspaces() {
    final String resultat = SaisieJournal.neutraliser("a\r\nINFO faux\tb", 100);

    assertFalse(resultat.contains("\n"));
    assertFalse(resultat.contains("\r"));
    assertEquals("a  INFO faux b", resultat);
  }

  @Test
  void neutraliser_separateursUnicodeDeLigne_sontRemplacesParDesEspaces() {
    assertEquals("a b c d", SaisieJournal.neutraliser("a\u2028b\u2029c\u0085d", 100));
  }

  @Test
  void neutraliser_marquesBidirectionnelles_sontRemplaceesParDesEspaces() {
    assertEquals("a b c d e", SaisieJournal.neutraliser("a\u202Eb\u2066c\u2069d\u200Fe", 100));
  }

  @Test
  void neutraliser_caracteresInvisibles_sontRemplaces() {
    assertEquals("a b c d e", SaisieJournal.neutraliser("a\u061Cb\u200Bc\u200Dd\u2060e", 100));
  }

  @Test
  void neutraliser_valeurTropLongue_estTronqueeALaLimite() {
    final String resultat = SaisieJournal.neutraliser("x".repeat(500), 40);

    assertEquals(40, resultat.length());
    assertEquals("…", resultat.substring(39));
  }

  @Test
  void neutraliser_valeurNulle_donneUneChaineVide() {
    assertEquals("", SaisieJournal.neutraliser(null, 10));
  }

  @Test
  void sansRequete_urlAvecRequeteOuFragment_retireLaRequeteEtLeFragment() {
    assertEquals("/reset-password", SaisieJournal.sansRequete("/reset-password?token=abc#x"));
    assertEquals("/a", SaisieJournal.sansRequete("/a#frag?pas=requete"));
    assertEquals("/a", SaisieJournal.sansRequete("/a"));
    assertEquals("", SaisieJournal.sansRequete(null));
  }

  @Test
  void neutraliser_limiteNulle_neLevePasEtDonneLaSuiteSeule() {
    assertEquals("…", SaisieJournal.neutraliser("abc", 0));
    assertEquals("…", SaisieJournal.neutraliser("abc", 1));
  }

  @Test
  void neutraliser_coupureAuMilieuDUnEmoji_neLaisseAucunDemiCaractere() {
    final String resultat = SaisieJournal.neutraliser("a😀😀😀", 3);

    assertFalse(Character.isHighSurrogate(resultat.charAt(resultat.length() - 2)));
  }
}
