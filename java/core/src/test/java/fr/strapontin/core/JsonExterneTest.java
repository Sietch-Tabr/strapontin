/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JsonExterneTest {

  @Test
  void tableOuNull_objet_retourneLaTable() {
    final Map<String, Object> table = Map.of("a", 1);

    assertEquals(table, JsonExterne.tableOuNull(table));
  }

  @Test
  void tableOuNull_absentOuAutreType_retourneNull() {
    assertNull(JsonExterne.tableOuNull(null));
    assertNull(JsonExterne.tableOuNull("texte"));
    assertNull(JsonExterne.tableOuNull(List.of()));
  }

  @Test
  void listeOuNull_tableau_retourneLaListe() {
    final List<Map<String, Object>> liste = List.of(Map.of("a", 1));

    assertEquals(liste, JsonExterne.listeOuNull(liste));
  }

  @Test
  void listeOuNull_absentOuAutreType_retourneNull() {
    assertNull(JsonExterne.listeOuNull(null));
    assertNull(JsonExterne.listeOuNull(Map.of()));
    assertNull(JsonExterne.listeOuNull("texte"));
  }
}
