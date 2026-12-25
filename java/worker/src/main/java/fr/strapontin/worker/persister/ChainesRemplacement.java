/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.persister;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Résolution des chaînes de remplacement transitives d'une réconciliation de
 * noms (salles, artistes).
 *
 * @since 3.2.4
 * @author Kwaite
 */
final class ChainesRemplacement {

  private static final int NB_NOMS_SANS_DOUBLON = 1;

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

  /**
   * Table de remplacement de chaque groupe, qui n'en sort jamais.
   * @param lot valeurs de concerts
   * @param cle groupe d'un concert
   * @param nom nom à réconcilier
   * @param ajouterDoublons remplacements trouvés dans un groupe
   * @return les remplacements par groupe
   */
  /* package-private : appelé par les réconciliations (même package). */
  static Map<String, Map<String, String>> parGroupe(
      final List<ValeurConcert> lot,
      final Function<ValeurConcert, String> cle,
      final Function<ValeurConcert, String> nom,
      final BiConsumer<List<String>, Map<String, String>> ajouterDoublons) {
    Objects.requireNonNull(lot, "lot");
    Objects.requireNonNull(cle, "cle");
    Objects.requireNonNull(nom, "nom");
    Objects.requireNonNull(ajouterDoublons, "ajouterDoublons");
    final Map<String, Set<String>> noms = new LinkedHashMap<>();
    for (final ValeurConcert concert : lot) {
      noms.computeIfAbsent(cle.apply(concert), _ -> new LinkedHashSet<>()).add(nom.apply(concert));
    }
    final Map<String, Map<String, String>> remplacements = new HashMap<>();
    noms.forEach((groupe, duGroupe) -> {
      if (duGroupe.size() > NB_NOMS_SANS_DOUBLON) {
        final Map<String, String> table = new HashMap<>();
        ajouterDoublons.accept(new ArrayList<>(duGroupe), table);
        resoudre(table);
        remplacements.put(groupe, table);
      }
    });
    return remplacements;
  }
}
