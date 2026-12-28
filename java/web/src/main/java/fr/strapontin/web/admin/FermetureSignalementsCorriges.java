/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import java.util.Map;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Referme les signalements dont la donnée vient d'être corrigée, sans
 * attendre le contrôle nocturne : la liste ne montre jamais une anomalie qui
 * n'existe plus.
 * @since 3.2.9
 * @author Kwaite
 */
@Component
class FermetureSignalementsCorriges {

  /** Fiches en absence à partir desquelles une salle est signalée. */
  /* package-private : même seuil que le contrôle du worker, vérifié par test. */
  static final int MIN_FICHES_EN_ABSENCE = 3;

  private static final String REQUETE =
      """
      UPDATE signalements_matching sm SET resolu_le = now()
      WHERE sm.resolu_le IS NULL AND (
        sm.entite_type = 'salle' AND NOT EXISTS (SELECT 1 FROM salles s WHERE s.id = sm.entite_id)
        OR sm.entite_type = 'artiste'
          AND NOT EXISTS (SELECT 1 FROM artistes a WHERE a.id = sm.entite_id)
        OR sm.entite_type = 'evenement' AND NOT EXISTS (
          SELECT 1 FROM evenements e WHERE e.id = sm.entite_id
            AND e.date >= CURRENT_DATE AND e.decision_admin IS NULL)
        OR sm.type IN ('creneau_double_meme_source', 'seance_dans_deux_salles',
                       'seance_site_et_billetterie', 'produit_eventim_double')
          AND sm.details ->> 'jumeau' IS NOT NULL
          AND (NOT EXISTS (SELECT 1 FROM evenements j
                           WHERE j.id = CAST(sm.details ->> 'jumeau' AS uuid)
                             AND j.statut IS DISTINCT FROM 'cancelled')
               OR EXISTS (SELECT 1 FROM evenements e
                          WHERE e.id = sm.entite_id AND e.statut = 'cancelled'))
        OR sm.type = 'creneau_double_meme_source' AND EXISTS (
          SELECT 1 FROM evenements e JOIN salles s ON s.id = e.salle_id
          WHERE e.id = sm.entite_id AND s.plusieurs_scenes)
        OR sm.type IN ('salle_sans_position', 'salle_sans_ville', 'salle_sans_departement',
                       'ville_salle_divergente') AND EXISTS (
          SELECT 1 FROM salles s WHERE s.id = sm.entite_id AND CASE sm.type
            WHEN 'salle_sans_position' THEN s.latitude IS NOT NULL
            WHEN 'salle_sans_ville' THEN s.ville IS NOT NULL
            WHEN 'salle_sans_departement' THEN s.dept IS NOT NULL
            ELSE s.ville_admin_le IS NOT NULL OR s.ville = sm.details ->> 'communeCalculee' END)
        OR sm.type IN ('position_hors_departement', 'position_source_eloignee',
                       'position_wikidata_incoherente') AND EXISTS (
          SELECT 1 FROM salles s WHERE s.id = sm.entite_id AND s.position_admin_le IS NOT NULL)
        OR sm.type IN ('position_source_eloignee', 'position_wikidata_incoherente') AND EXISTS (
          SELECT 1 FROM salles s WHERE s.id = sm.entite_id AND s.wikidata_id IS NULL)
        OR sm.type = 'salle_fiches_en_absence' AND (
          SELECT count(*) FROM evenements e
          WHERE e.salle_id = sm.entite_id AND e.date >= CURRENT_DATE AND e.maintenu_le IS NULL
            AND e.statut IS DISTINCT FROM 'cancelled' AND e.absences_consecutives >= :seuil)
          < :minimum
        OR sm.type = 'fiche_suivie_en_absence' AND EXISTS (
          SELECT 1 FROM evenements e WHERE e.id = sm.entite_id
            AND (e.absences_consecutives = 0 OR e.maintenu_le IS NOT NULL)))
      """;

  private final NamedParameterJdbcTemplate jdbc;

  /* package-private : instancié par Spring et les tests du package. */
  FermetureSignalementsCorriges(final NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * @return nombre de signalements refermés
   */
  /* package-private : appelé à chaque lecture et décision (même package). */
  int fermer() {
    return jdbc.update(
        REQUETE,
        Map.of(
            "seuil", FichesSignaleesRepository.SEUIL_ABSENCES, "minimum", MIN_FICHES_EN_ABSENCE));
  }
}
