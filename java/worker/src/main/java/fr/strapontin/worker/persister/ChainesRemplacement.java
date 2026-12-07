/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.persister;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Résolution des chaînes de remplacement transitives d'une réconciliation de
 * noms (salles, artistes).
 *
 * @since 3.2.4
 * @author Kwaite
 */
final class ChainesRemplacement {

  private ChainesRemplacement() {}

  /**
   * Résout les chaînes sur place : si A→B et B→C, A→C. Un cycle (A→B, B→A)
   * s'arrête au premier nom déjà vu au lieu de boucler.
   *
   * @param remplacements table de remplacement à résoudre
   */
  /* package-private : appelé par les réconciliations (même package). */
  static void resoudre(final Map<String, String> remplacements) {
    Objects.requireNonNull(remplacements, "remplacements");
    for (final String cle : new ArrayList<>(remplacements.keySet())) {
      String valeur = cle;
      final Set<String> vus = new HashSet<>();
      while (remplacements.containsKey(valeur)
          && !remplacements.get(valeur).equals(valeur)
          && vus.add(valeur)) {
        valeur = remplacements.get(valeur);
      }
      remplacements.put(cle, valeur);
    }
  }
}
