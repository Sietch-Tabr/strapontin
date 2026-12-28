/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.enrichissement;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Éléments Wikidata que l'administrateur a écartés, salle par salle : ni
 * rattachés de nouveau, ni signalés de nouveau.
 * @since 3.2.9
 * @author Kwaite
 */
final class ElementsEcartes {

  private final Set<String> couples;

  private ElementsEcartes(final Set<String> couples) {
    this.couples = couples;
  }

  /**
   * @param jdbc accès JDBC
   * @return éléments écartés à cet instant
   */
  /* package-private : appelé par EnrichissementSallesService. */
  static ElementsEcartes lire(final NamedParameterJdbcTemplate jdbc) {
    return new ElementsEcartes(
        Set.copyOf(
            jdbc.queryForList(
                "SELECT id::text || '|' || unnest(wikidata_ecartes) FROM salles",
                Map.of(),
                String.class)));
  }

  /* package-private : appelé par EnrichissementSallesService. */
  boolean contient(final UUID salle, final Object element) {
    return couples.contains(salle + "|" + element);
  }
}
