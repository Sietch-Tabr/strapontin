/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.persister;

import fr.strapontin.core.ObservationFusionnee;
import java.sql.Types;
import java.util.Objects;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Rafraîchit les observations des autres billetteries que le dédoublonnage
 * a absorbées dans un concert, et la fiche qui les porte : leur produit est
 * publié, la fiche ne doit ni vieillir ni compter d'absence. Seules les
 * observations déjà connues, du même jour, sont touchées.
 * @since 3.2.3
 * @author Kwaite
 */
@Component
final class RafraichissementObservationsAbsorbees {

  private final NamedParameterJdbcTemplate jdbc;

  /* package-private : instancié par Spring et appelé par PersisterConcerts. */
  RafraichissementObservationsAbsorbees(final NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * @param concert concert dont les observations absorbées sont rafraîchies
   */
  /* package-private : appelé par PersisterConcerts (même package). */
  void rafraichir(final ValeurConcert concert) {
    Objects.requireNonNull(concert, "concert");
    for (final ObservationFusionnee observation : concert.observationsAbsorbees()) {
      jdbc.update(
          """
          WITH rafraichies AS (
            UPDATE observations o SET statut = COALESCE(:statut, o.statut), updated_at = now()
            FROM evenements e
            WHERE e.id = o.evenement_id AND e.date = CAST(:date AS date)
              AND o.source = CAST(:source AS source_concert) AND o.url = :url
            RETURNING o.evenement_id)
          UPDATE evenements SET absences_consecutives = 0, absence_detectee_le = NULL,
              suppression_suggeree_le = NULL, updated_at = now()
          WHERE id IN (SELECT evenement_id FROM rafraichies)
          """,
          new MapSqlParameterSource()
              .addValue("statut", observation.statut())
              .addValue("date", concert.date(), Types.DATE)
              .addValue("source", observation.source())
              .addValue("url", observation.url()));
    }
  }
}
