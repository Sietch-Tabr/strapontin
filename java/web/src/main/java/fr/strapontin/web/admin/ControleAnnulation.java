/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import fr.strapontin.web.ErreurMetier;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Refuse d'annuler une décision dont l'état d'avant ne peut plus être remis
 * sans dommage, en disant pourquoi.
 * @since 3.2.9
 * @author Kwaite
 */
final class ControleAnnulation {

  private static final Map<String, String> REFUS = new LinkedHashMap<>();

  static {
    REFUS.put(
        """
        SELECT EXISTS (
          SELECT 1 FROM signalements_matching courante
          JOIN signalements_matching suivante ON suivante.resolution IS NOT NULL
            AND suivante.id <> courante.id AND suivante.resolu_le > courante.resolu_le
          CROSS JOIN unnest(ARRAY['salles', 'fiches']) AS genre
          CROSS JOIN LATERAL jsonb_array_elements(courante.avant -> genre) AS ligne
          CROSS JOIN LATERAL jsonb_array_elements(suivante.avant -> genre) AS autre
          CROSS JOIN LATERAL jsonb_object_keys(ligne) AS cle
          WHERE courante.id = :id AND autre ->> 'id' = ligne ->> 'id'
            AND cle <> 'id' AND jsonb_exists(autre, cle))
        """,
        "Une décision plus récente porte sur la même salle ou la même fiche : l'annuler d'abord.");
    REFUS.put(
        """
        SELECT jsonb_array_length(COALESCE(e.avant -> 'salles', '[]')) > 0 AND NOT EXISTS (
            SELECT 1 FROM jsonb_array_elements(e.avant -> 'salles') l
            JOIN salles s ON s.id = CAST(l ->> 'id' AS uuid))
          OR jsonb_array_length(COALESCE(e.avant -> 'fiches', '[]')) > 0
            AND jsonb_array_length(COALESCE(e.avant -> 'salles', '[]')) = 0 AND NOT EXISTS (
            SELECT 1 FROM jsonb_array_elements(e.avant -> 'fiches') l
            JOIN evenements f ON f.id = CAST(l ->> 'id' AS uuid))
        FROM (SELECT CAST(:avant AS jsonb) AS avant) e
        """,
        "La salle ou la fiche n'existe plus : cette décision ne peut plus être annulée.");
    REFUS.put(
        """
        SELECT EXISTS (
          SELECT 1 FROM jsonb_array_elements(CAST(:avant AS jsonb) -> 'salles') l
          JOIN salles s ON s.wikidata_id = l ->> 'wikidata_id'
            AND s.id <> CAST(l ->> 'id' AS uuid))
        """,
        "L'élément Wikidata est désormais porté par une autre salle : annulation impossible.");
  }

  private ControleAnnulation() {}

  /**
   * @param jdbc accès JDBC, dans la transaction de l'annulation
   * @param params signalement ({@code id}) et état conservé ({@code avant})
   * @throws ErreurMetier si l'annulation est impossible
   */
  /* package-private : appelé par DecisionsSignalement (même package). */
  static void verifier(final NamedParameterJdbcTemplate jdbc, final Map<String, Object> params) {
    REFUS.forEach((requete, message) -> {
      if (Boolean.TRUE.equals(jdbc.queryForObject(requete, params, Boolean.class))) {
        throw new ErreurMetier(message, 409);
      }
    });
  }
}
