/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EmpreinteJournalTest {

  @Test
  void empreinteDe_valeurConnue_retourneLeDebutDuSha256() {
    assertEquals("4d6f878d3916c184", EmpreinteJournal.empreinteDe("a@b.fr"));
  }

  @Test
  void empreinteDe_deuxValeursDeMemeHashCode_donnentDesEmpreintesDifferentes() {
    // "Aa" et "BB" ont le même String.hashCode() (2112).
    assertEquals("Aa".hashCode(), "BB".hashCode());
    assertNotEquals(EmpreinteJournal.empreinteDe("Aa"), EmpreinteJournal.empreinteDe("BB"));
  }

  @Test
  void empreinteDe_valeur_estStableEtSeizeCaracteresHexadecimaux() {
    final String empreinte = EmpreinteJournal.empreinteDe("utilisateur@exemple.fr");

    assertEquals(empreinte, EmpreinteJournal.empreinteDe("utilisateur@exemple.fr"));
    assertTrue(empreinte.matches("[0-9a-f]{16}"));
  }

  @Test
  void empreinteDe_valeurNulle_retourneAbsente() {
    assertEquals("absente", EmpreinteJournal.empreinteDe(null));
  }
}
