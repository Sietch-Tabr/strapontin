/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.eventim;

import java.util.List;
import java.util.Optional;

/**
 * Fournit les villes (orthographe Eventim) à interroger pour des départements —
 * l'API n'expose aucun filtre par département ni code postal ({@code query}
 * est ignoré), seulement {@code city_names}.
 *
 * @since 3.0.1
 * @author Kwaite
 */
@FunctionalInterface
public interface FournisseurVillesEventim {

  /**
   * @param depts codes département
   * @return villes à interroger, vide si aucune connue
   */
  List<String> villes(List<String> depts);

  /**
   * Lieux déjà enregistrés : la collecte par région lit alors aussi les lieux
   * de théâtre et d'humour qui n'y figurent pas.
   * @param depts codes département
   * @return libellés Eventim connus, vide pour ne chercher aucun lieu
   */
  default Optional<List<String>> lieuxConnus(final List<String> depts) {
    return Optional.empty();
  }
}
