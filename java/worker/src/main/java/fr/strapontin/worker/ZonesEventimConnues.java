/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker;

import fr.strapontin.sources.eventim.FournisseurVillesEventim;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Ce que la base connaît d'Eventim dans des départements : les villes de ses
 * lieux déjà observés, complétées de celles des salles (tirets remplacés,
 * orthographe Eventim), et les libellés de ses lieux.
 * @since 3.2.9
 * @author Kwaite
 */
final class ZonesEventimConnues implements FournisseurVillesEventim {

  private final NamedParameterJdbcTemplate jdbc;

  /* package-private : instancié par WorkerConfiguration. */
  ZonesEventimConnues(final NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public List<String> villes(final List<String> depts) {
    return lire(
        """
        SELECT DISTINCT ville FROM (
          SELECT ss.ville_source AS ville FROM salle_sources ss
          JOIN salles s ON s.id = ss.salle_id
          WHERE ss.source = 'eventim' AND ss.ville_source IS NOT NULL AND s.dept IN (:depts)
          UNION
          SELECT replace(s.ville, '-', ' ') FROM salles s
          WHERE s.ville IS NOT NULL AND s.dept IN (:depts)
        ) v ORDER BY ville
        """,
        depts);
  }

  @Override
  public Optional<List<String>> lieuxConnus(final List<String> depts) {
    return Optional.of(
        lire(
            """
            SELECT DISTINCT ss.libelle_source FROM salle_sources ss
            JOIN salles s ON s.id = ss.salle_id
            WHERE ss.source = 'eventim' AND ss.libelle_source IS NOT NULL AND s.dept IN (:depts)
            """,
            depts));
  }

  private List<String> lire(final String sql, final List<String> depts) {
    return jdbc.queryForList(sql, Map.of("depts", depts), String.class);
  }
}
