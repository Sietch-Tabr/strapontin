/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.sante;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Salle sans département qui porte des fiches à venir : un lieu hors de France
 * ou un lieu français que ni son code postal ni son géocodage n'ont situé, hors
 * de tout périmètre d'utilisateur.
 * @since 3.2.5
 * @author Kwaite
 */
final class ControleSallesSansDepartement {

  private static final String TYPE_SIGNALEMENT = "salle_sans_departement";

  private final NamedParameterJdbcTemplate jdbc;
  private final PublicationAnomalies publication;

  /* package-private : instancié par ControleInvariantsDonnees. */
  ControleSallesSansDepartement(
      final NamedParameterJdbcTemplate jdbc, final SignalementMatchingService signalements) {
    this.jdbc = jdbc;
    this.publication = new PublicationAnomalies(signalements);
  }

  /**
   * @return nombre de salles sans département à fiches à venir
   */
  /* package-private : appelé par ControleInvariantsDonnees. */
  int verifier() {
    return publication.publier(TYPE_SIGNALEMENT, "salle", sallesSansDepartement());
  }

  private Map<UUID, Map<String, Object>> sallesSansDepartement() {
    final Map<UUID, Map<String, Object>> anomalies = new LinkedHashMap<>();
    jdbc.query(
        """
        SELECT s.id, s.nom, s.ville, count(*) AS nb
        FROM salles s JOIN evenements e ON e.salle_id = s.id AND e.date >= CURRENT_DATE
        WHERE s.dept IS NULL OR s.dept = ''
        GROUP BY s.id, s.nom, s.ville
        """,
        Map.of(),
        rs -> {
          final Map<String, Object> details = new LinkedHashMap<>();
          details.put("salle", rs.getString("nom"));
          details.put("ville", rs.getString("ville"));
          details.put("concerts", rs.getLong("nb"));
          anomalies.put(rs.getObject("id", UUID.class), details);
        });
    return anomalies;
  }
}
