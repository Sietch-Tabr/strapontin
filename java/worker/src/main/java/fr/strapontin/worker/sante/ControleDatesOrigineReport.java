/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.sante;

import fr.strapontin.core.ReglesCommunes;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Fiche restée à la date d'origine d'un report : Ticketmaster a déplacé la
 * séance (statut reporté, nouvelle date) alors qu'une autre billetterie publie
 * encore la date d'origine, au moins un mois avant, à une heure voisine. Deux
 * dates réelles d'une tournée ont la même allure : un administrateur tranche.
 * @since 3.2.7
 * @author Kwaite
 */
final class ControleDatesOrigineReport {

  private static final String SQL =
      """
      WITH t AS (
        SELECT e.id, e.salle_id, e.artiste_id, e.artiste_norm, e.date, e.heure
        FROM evenements e
        WHERE e.statut = 'rescheduled' AND e.date >= CURRENT_DATE
          AND e.salle_id IS NOT NULL
          AND EXISTS (SELECT 1 FROM observations o
                      WHERE o.evenement_id = e.id AND o.source = 'ticketmaster')),
      origine AS (
        SELECT e.id, e.salle_id, e.artiste_id, e.artiste_norm, e.date, e.heure
        FROM evenements e
        WHERE e.date >= CURRENT_DATE AND e.statut IS DISTINCT FROM 'cancelled'
          AND e.salle_id IS NOT NULL
          AND NOT EXISTS (SELECT 1 FROM observations o
                          WHERE o.evenement_id = e.id AND o.source = 'ticketmaster')),
      paires AS (
        SELECT o.id AS origine, t.id AS reporte, o.artiste_norm,
               o.date AS date_origine, t.date AS date_report
        FROM t JOIN origine o ON o.salle_id = t.salle_id
         AND o.date <= t.date - 30 AND o.date > t.date - 800
         AND (o.heure IS NULL OR t.heure IS NULL
              OR abs(extract(epoch FROM (o.heure - t.heure))) <= :ecartSecondes)
         AND ((o.artiste_id IS NOT NULL AND o.artiste_id = t.artiste_id)
              OR o.artiste_norm = t.artiste_norm))
      SELECT p.origine, p.reporte, p.artiste_norm,
             CAST(p.date_origine AS text) AS date_origine,
             CAST(p.date_report AS text) AS date_report
      FROM paires p
      WHERE (SELECT count(*) FROM paires q WHERE q.origine = p.origine) = 1
        AND (SELECT count(*) FROM paires q WHERE q.reporte = p.reporte) = 1
      """;

  private final NamedParameterJdbcTemplate jdbc;
  private final PublicationAnomalies publication;

  /* package-private : instancié par ControleInvariantsComplementaires. */
  ControleDatesOrigineReport(
      final NamedParameterJdbcTemplate jdbc, final PublicationAnomalies publication) {
    this.jdbc = jdbc;
    this.publication = publication;
  }

  /**
   * @return nombre de fiches signalées
   */
  /* package-private : appelé par ControleInvariantsComplementaires. */
  int verifier() {
    final Map<UUID, Map<String, Object>> anomalies = new LinkedHashMap<>();
    jdbc.query(
        SQL,
        Map.of("ecartSecondes", ReglesCommunes.ECART_MAX_HEURE_SECONDES),
        rs -> {
          final Map<String, Object> details = new LinkedHashMap<>();
          details.put("artisteNorm", rs.getString("artiste_norm"));
          details.put("date", rs.getString("date_origine"));
          details.put("dateReport", rs.getString("date_report"));
          details.put("jumeau", rs.getObject("reporte", UUID.class).toString());
          anomalies.put(rs.getObject("origine", UUID.class), details);
        });
    return publication.publier("date_origine_report", "evenement", anomalies);
  }
}
