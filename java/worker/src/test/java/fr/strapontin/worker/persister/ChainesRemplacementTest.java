/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.persister;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Tests de {@link ChainesRemplacement}.
 *
 * @since 3.2.4
 * @author Kwaite
 */
class ChainesRemplacementTest {

  @Test
  void resoudre_cascadeATroisNoms_ramenePartoutAuDernier() {
    final Map<String, String> remplacements = new HashMap<>(Map.of("a", "b", "b", "c"));

    ChainesRemplacement.resoudre(remplacements);

    assertEquals("c", remplacements.get("a"));
    assertEquals("c", remplacements.get("b"));
  }

  @Test
  @Timeout(5)
  void resoudre_cycle_neBouclePasEtTermine() {
    // Ordre d'insertion fixé : la valeur retenue dans un cycle dépend de l'ordre de parcours.
    final Map<String, String> remplacements = new LinkedHashMap<>();
    remplacements.put("a", "b");
    remplacements.put("b", "a");

    ChainesRemplacement.resoudre(remplacements);

    assertEquals(Map.of("a", "a", "b", "a"), remplacements);
  }

  @Test
  void resoudre_tableVide_resteVide() {
    final Map<String, String> remplacements = new HashMap<>();

    ChainesRemplacement.resoudre(remplacements);

    assertEquals(0, remplacements.size());
  }
}
