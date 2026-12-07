/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.persister;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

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
  void resoudre_cycle_neBouclePasEtTermine() {
    final Map<String, String> remplacements = new HashMap<>(Map.of("a", "b", "b", "a"));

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
