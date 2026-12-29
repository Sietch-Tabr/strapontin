/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Règle unique de fusion de deux salles hors événements, appliquée par
 * l'administration (web) et la fusion nocturne (worker) : abonnements, lieux
 * des sources, métadonnées et sous-salles de la salle absorbée.
 * @since 3.1.4
 * @author Kwaite
 */
public final class FusionSallesSql {

  private static final String CLE_SOURCE = "source";
  private static final String CLE_CIBLE = "cible";

  private FusionSallesSql() {}

  /**
   * Supprime les abonnements en double de la salle absorbée, réassigne le
   * reste et garde tous ses lieux (la clé source/identifiant est indépendante).
   * @param jdbc accès JDBC (dans la transaction de la fusion)
   * @param ids paramètres {@code source} et {@code cible} (identifiants texte)
   * @return les lieux reportés sur la salle conservée, {@code source:identifiant}
   */
  public static List<String> reporterAbonnementsEtLieux(
      final NamedParameterJdbcTemplate jdbc, final Map<String, Object> ids) {
    Objects.requireNonNull(jdbc, "jdbc");
    jdbc.update(
        """
        DELETE FROM user_salles
        WHERE salle_id = CAST(:source AS uuid)
          AND EXISTS (
            SELECT 1 FROM user_salles u2
            WHERE u2.user_id = user_salles.user_id AND u2.salle_id = CAST(:cible AS uuid)
          )
        """,
        ids);
    jdbc.update(
        "UPDATE user_salles SET salle_id = CAST(:cible AS uuid) WHERE salle_id = CAST(:source"
            + " AS uuid)",
        ids);
    final List<String> lieuxReportes =
        jdbc.queryForList(
            "SELECT source || ':' || identifiant_externe FROM salle_sources"
                + " WHERE salle_id = CAST(:source AS uuid) ORDER BY 1",
            ids,
            String.class);
    jdbc.update(
        "UPDATE salle_sources SET salle_id = CAST(:cible AS uuid) WHERE salle_id = CAST(:source AS"
            + " uuid)",
        ids);
    return lieuxReportes;
  }

  /**
   * La cible garde ses métadonnées et récupère celles de la source qu'elle n'a
   * pas ; si elle était elle-même une sous-salle de la source, elle hérite du
   * parent de la source plutôt que de rester rattachée à une salle sur le
   * point d'être supprimée.
   * @param jdbc accès JDBC (dans la transaction de la fusion)
   * @param ids paramètres {@code source} et {@code cible} (identifiants texte)
   */
  public static void reporterMetadonnees(
      final NamedParameterJdbcTemplate jdbc, final Map<String, Object> ids) {
    Objects.requireNonNull(jdbc, "jdbc");
    // Retiré de la source avant report : l'index unique refuse deux porteurs.
    final List<String> identifiants =
        jdbc.queryForList(
            "UPDATE salles SET wikidata_id = NULL WHERE id = CAST(:source AS uuid)"
                + " RETURNING old.wikidata_id",
            ids,
            String.class);
    final Map<String, Object> parametres = new HashMap<>(ids);
    parametres.put("wikidata", identifiants.isEmpty() ? null : identifiants.getFirst());
    jdbc.update(
        """
        UPDATE salles SET
          -- Un élément écarté de la salle conservée ferait rejeter toute la mise à jour.
          wikidata_id = COALESCE(wikidata_id,
            CASE WHEN CAST(:wikidata AS text) = ANY (wikidata_ecartes) THEN NULL
                 ELSE CAST(:wikidata AS text) END),
          nom_affiche = COALESCE(nom_affiche, (SELECT nom_affiche FROM salles WHERE id = CAST(:source AS uuid))),
          plusieurs_scenes = plusieurs_scenes
            OR COALESCE((SELECT plusieurs_scenes FROM salles WHERE id = CAST(:source AS uuid)), false),
          wikidata_ecartes = wikidata_ecartes
            || (SELECT wikidata_ecartes FROM salles WHERE id = CAST(:source AS uuid))
        WHERE id = CAST(:cible AS uuid)
        """,
        parametres);
    reporterValeursAdministrateur(jdbc, ids);
    jdbc.update(
        "UPDATE salles SET salle_parent_id ="
            + " (SELECT salle_parent_id FROM salles WHERE id = CAST(:source AS uuid))"
            + " WHERE id = CAST(:cible AS uuid) AND salle_parent_id = CAST(:source AS uuid)",
        ids);
  }

  // Une valeur décidée par l'administrateur sur la salle absorbée l'emporte sur
  // une valeur calculée de la salle conservée.
  private static void reporterValeursAdministrateur(
      final NamedParameterJdbcTemplate jdbc, final Map<String, Object> ids) {
    jdbc.update(
        """
        UPDATE salles c SET latitude = s.latitude, longitude = s.longitude,
          origine_position = s.origine_position, position_admin_le = s.position_admin_le
        FROM salles s
        WHERE c.id = CAST(:cible AS uuid) AND s.id = CAST(:source AS uuid)
          AND s.position_admin_le IS NOT NULL AND c.position_admin_le IS NULL
        """,
        ids);
    jdbc.update(
        """
        UPDATE salles c SET
          ville = CASE WHEN c.ville_admin_le IS NULL AND s.ville_admin_le IS NOT NULL
                       THEN s.ville ELSE c.ville END,
          dept = CASE WHEN c.dept_admin_le IS NULL AND s.dept_admin_le IS NOT NULL
                      THEN s.dept ELSE c.dept END,
          ville_admin_le = COALESCE(c.ville_admin_le, s.ville_admin_le),
          dept_admin_le = COALESCE(c.dept_admin_le, s.dept_admin_le)
        FROM salles s
        WHERE c.id = CAST(:cible AS uuid) AND s.id = CAST(:source AS uuid)
          AND (s.ville_admin_le IS NOT NULL OR s.dept_admin_le IS NOT NULL)
        """,
        ids);
  }

  /**
   * Réassigne à la cible les sous-salles de la source, sauf celles dont la
   * cible est un descendant (cycle) : elles sont détachées (parent NULL).
   * @param jdbc accès JDBC (dans la transaction de la fusion)
   * @param cibleId salle conservée
   * @param sourceId salle absorbée
   * @return les sous-salles détachées, à signaler pour revue manuelle
   */
  public static List<UUID> reassignerSousSallesSansCycle(
      final NamedParameterJdbcTemplate jdbc, final UUID cibleId, final UUID sourceId) {
    Objects.requireNonNull(cibleId, "cibleId");
    Objects.requireNonNull(jdbc, "jdbc");
    Objects.requireNonNull(sourceId, "sourceId");
    final List<UUID> enfants =
        jdbc.query(
            "SELECT id FROM salles WHERE salle_parent_id = CAST(:source AS uuid) AND id !="
                + " CAST(:cible AS uuid)",
            Map.of(CLE_SOURCE, sourceId.toString(), CLE_CIBLE, cibleId.toString()),
            (rs, _) -> rs.getObject("id", UUID.class));
    final List<UUID> detaches = new ArrayList<>();
    for (final UUID enfant : enfants) {
      if (SalleHierarchie.creeraitCycle(cibleId, enfant, id -> lireSalleParentId(jdbc, id))) {
        jdbc.update(
            "UPDATE salles SET salle_parent_id = NULL WHERE id = CAST(:id AS uuid)",
            Map.of("id", enfant.toString()));
        detaches.add(enfant);
      } else {
        jdbc.update(
            "UPDATE salles SET salle_parent_id = CAST(:cible AS uuid) WHERE id = CAST(:id AS"
                + " uuid)",
            Map.of(CLE_CIBLE, cibleId.toString(), "id", enfant.toString()));
      }
    }
    return detaches;
  }

  // Accès direct à la liste : findFirst() lève une NullPointerException
  // si l'unique élément est null (salle racine sans parent).
  private static UUID lireSalleParentId(final NamedParameterJdbcTemplate jdbc, final UUID salleId) {
    final List<UUID> resultat =
        jdbc.query(
            "SELECT salle_parent_id FROM salles WHERE id = CAST(:id AS uuid)",
            Map.of("id", salleId.toString()),
            (rs, _) -> (UUID) rs.getObject("salle_parent_id"));
    return resultat.isEmpty() ? null : resultat.get(0);
  }
}
