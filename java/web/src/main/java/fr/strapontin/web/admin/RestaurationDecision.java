/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Remet en base l'état conservé avant une décision (voir {@link
 * DecisionsSignalement#instantane}).
 * @since 3.2.9
 * @author Kwaite
 */
final class RestaurationDecision {

  // Une requête sans sa clé dans l'état conservé ne fait rien ; une colonne
  // absente de l'état garde sa valeur actuelle.
  private static final List<String> REQUETES =
      List.of(
          """
          UPDATE salles s SET latitude = x.latitude, longitude = x.longitude,
            origine_position = x.origine_position, position_admin_le = x.position_admin_le,
            ville = x.ville, ville_admin_le = x.ville_admin_le,
            dept = x.dept, dept_admin_le = x.dept_admin_le,
            wikidata_id = x.wikidata_id, wikidata_ecartes = x.wikidata_ecartes,
            nom_affiche = x.nom_affiche, plusieurs_scenes = x.plusieurs_scenes
          FROM (SELECT r.* FROM jsonb_array_elements(CAST(:avant AS jsonb) -> 'salles') l
                JOIN salles t ON t.id = CAST(l ->> 'id' AS uuid)
                CROSS JOIN LATERAL jsonb_populate_record(t, l) r) x
          WHERE s.id = x.id
          """,
          """
          UPDATE evenements e SET ville = x.ville, dept = x.dept, statut = x.statut, annule_le = x.annule_le,
            decision_admin = x.decision_admin, decision_admin_le = x.decision_admin_le,
            absences_consecutives = x.absences_consecutives,
            absence_detectee_le = x.absence_detectee_le,
            suppression_suggeree_le = x.suppression_suggeree_le, maintenu_le = x.maintenu_le
          FROM (SELECT r.* FROM jsonb_array_elements(CAST(:avant AS jsonb) -> 'fiches') l
                JOIN evenements t ON t.id = CAST(l ->> 'id' AS uuid)
                CROSS JOIN LATERAL jsonb_populate_record(t, l) r) x
          WHERE e.id = x.id
          """,
          """
          DELETE FROM salles_paires_distinctes
          WHERE salle_a = CAST(CAST(:avant AS jsonb) ->> 'paireA' AS uuid)
            AND salle_b = CAST(CAST(:avant AS jsonb) ->> 'paireB' AS uuid)
          """,
          """
          UPDATE salles SET doublon_signale = CAST(CAST(:avant AS jsonb) ->> 'doublon' AS uuid)
          WHERE id = CAST(CAST(:avant AS jsonb) ->> 'doublonDe' AS uuid)
            AND EXISTS (SELECT 1 FROM salles o
                        WHERE o.id = CAST(CAST(:avant AS jsonb) ->> 'doublon' AS uuid))
          """,
          """
          UPDATE salle_sources SET contamination_acceptee_le = NULL
          WHERE salle_id = CAST(CAST(:avant AS jsonb) ->> 'contaminee' AS uuid)
            AND split_part(substring(identifiant_externe FROM 10), '@', 1)
                = ANY(string_to_array(CAST(:avant AS jsonb) ->> 'contamination', '|'))
          """,
          """
          UPDATE salles SET contamination_signalee = CAST(:avant AS jsonb) ->> 'contamination'
          WHERE id = CAST(CAST(:avant AS jsonb) ->> 'contaminee' AS uuid)
          """,
          """
          UPDATE artiste_sources SET necessite_intervention_le = now(), nom_tm_ignore = NULL
          WHERE artiste_id = CAST(CAST(:avant AS jsonb) ->> 'intervention' AS uuid)
            AND source = 'ticketmaster' AND nom_tm_incoherent IS NOT NULL
          """,
          """
          UPDATE couverture_departements SET couverture_connue_le = NULL
          WHERE dept = CAST(:avant AS jsonb) ->> 'departement'
          """);

  private RestaurationDecision() {}

  /**
   * @param jdbc accès JDBC, dans la transaction de l'annulation
   * @param params état conservé, sous la clé {@code avant}
   */
  /* package-private : appelé par DecisionsSignalement (même package). */
  static void restaurer(final NamedParameterJdbcTemplate jdbc, final Map<String, Object> params) {
    REQUETES.forEach(requete -> jdbc.update(requete, params));
  }
}
