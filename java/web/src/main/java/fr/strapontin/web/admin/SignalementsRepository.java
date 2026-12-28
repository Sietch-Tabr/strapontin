/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Lecture paginée des signalements, quatre mécanismes réunis.
 * @since 3.2.9
 * @author Kwaite
 */
@Repository
class SignalementsRepository {

  private static final String CLE_AUTOMATIQUES = "automatiques";

  // Une fiche écartée n'est plus dans la vue concerts : son nom vient alors
  // de ses propres colonnes.
  private static final String SQL_LISTE =
      """
      SELECT t.*, COALESCE(s.nom_affiche, s.nom, a.nom_affiche, a.nom, u.username,
               NULLIF(concat_ws(' · ', COALESCE(c.artiste, ev.artiste_norm), to_char(ev.date, 'DD/MM/YYYY'),
                                COALESCE(c.salle, ev.salle_norm)), ''),
               CASE WHEN t.entite_type = 'departement'
                    THEN 'Département ' || (t.details::jsonb ->> 'departement') END)
               AS entite_nom,
             NULLIF(concat_ws(' · ', COALESCE(o.nom_affiche, o.nom),
                              NULLIF(concat_ws(' ', o.ville, o.dept), '')), '') AS autre_salle_nom
      FROM (
        %s
      ) t
      LEFT JOIN salles s ON t.entite_type = 'salle' AND s.id = t.entite_id
      LEFT JOIN salles o ON o.id = CASE WHEN pg_input_is_valid(t.autre_salle_id, 'uuid')
                                        THEN t.autre_salle_id::uuid END
      LEFT JOIN artistes a ON t.entite_type = 'artiste' AND a.id = t.entite_id
      LEFT JOIN evenements ev ON t.entite_type = 'evenement' AND ev.id = t.entite_id
      LEFT JOIN concerts c ON t.entite_type = 'evenement' AND c.id = t.entite_id
      -- L'entité d'un signalement est un UUID, dérivé de l'identifiant texte du compte.
      LEFT JOIN users u ON t.entite_type = 'utilisateur'
                       AND u.id = COALESCE(t.utilisateur_id, t.entite_id::text)
      ORDER BY COALESCE(t.prise_le, t.detecte_le) DESC NULLS LAST, t.categorie, t.id
      LIMIT :taille OFFSET :offset
      """;

  private static final String SQL_TABLE =
      """
        SELECT 'nouveau' AS categorie, sm.id::text AS id, sm.type AS type,
               sm.entite_type AS entite_type, sm.entite_id AS entite_id,
               sm.confiance AS confiance, sm.detecte_le AS detecte_le,
               NULLIF((sm.details - 'salleExistante' - 'autreSalleId')::text, '{}') AS details,
               sm.details ->> 'userId' AS utilisateur_id,
               COALESCE(sm.details ->> 'salleExistante', sm.details ->> 'autreSalleId')
                   AS autre_salle_id,
               sm.resolution AS resolution, sm.motif AS motif, sm.resolu_le AS prise_le
        FROM signalements_matching sm
      """;

  private static final String SQL_ETABLIS =
      """
        SELECT 'necessite_intervention', a.artiste_id::text, 'necessite_intervention',
               'artiste', a.artiste_id, 'moyenne', a.necessite_intervention_le, NULL, NULL,
               NULL, NULL, NULL, NULL
        FROM artiste_sources a WHERE a.necessite_intervention_le IS NOT NULL
        UNION ALL
        SELECT 'contamination_salle', s.id::text, 'contamination_salle', 'salle',
               s.id, 'moyenne', NULL, s.contamination_signalee, NULL, NULL, NULL, NULL, NULL
        FROM salles s WHERE s.contamination_signalee IS NOT NULL
        UNION ALL
        SELECT 'doublon_salle', s.id::text, 'doublon_salle', 'salle', s.id, 'moyenne',
               NULL, NULL, NULL, s.doublon_signale::text, NULL, NULL, NULL
        FROM salles s WHERE s.doublon_signale IS NOT NULL
      """;

  private static final String ACTIFS_A_TRAITER =
      " WHERE sm.resolu_le IS NULL AND sm.type NOT IN (:automatiques) ";
  private static final String ACTIFS_AUTOMATIQUES =
      " WHERE sm.resolu_le IS NULL AND sm.type IN (:automatiques) ";
  private static final String TRAITES_RECEMMENT =
      " WHERE sm.resolution IS NOT NULL AND sm.resolu_le > now() - interval '30 days' ";

  private final NamedParameterJdbcTemplate jdbc;

  /* package-private : instancié par Spring et les tests du package. */
  SignalementsRepository(final NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /* package-private : appelé par SignalementsAdminService (même package). */
  List<EntreeSignalement> lister(final VueSignalements vue, final int taille, final int page) {
    final String lignes =
        switch (vue) {
          case A_TRAITER -> SQL_TABLE + ACTIFS_A_TRAITER + " UNION ALL " + SQL_ETABLIS;
          case AUTOMATIQUES -> SQL_TABLE + ACTIFS_AUTOMATIQUES;
          case TRAITES -> SQL_TABLE + TRAITES_RECEMMENT;
        };
    return jdbc.query(
        SQL_LISTE.formatted(lignes),
        Map.of(CLE_AUTOMATIQUES, automatiques(), "taille", taille, "offset", page * taille),
        (rs, _) -> lire(rs));
  }

  /* package-private : appelé par SignalementsAdminService (même package). */
  ReponseSignalements.Totaux totaux() {
    return jdbc.queryForObject(
        """
        SELECT
          (SELECT COUNT(*) FROM signalements_matching sm %s)
          + (SELECT COUNT(*) FROM artiste_sources WHERE necessite_intervention_le IS NOT NULL)
          + (SELECT COUNT(*) FROM salles WHERE contamination_signalee IS NOT NULL)
          + (SELECT COUNT(*) FROM salles WHERE doublon_signale IS NOT NULL) AS a_traiter,
          (SELECT COUNT(*) FROM signalements_matching sm %s) AS automatiques,
          (SELECT COUNT(*) FROM signalements_matching sm %s) AS traites
        """
            .formatted(ACTIFS_A_TRAITER, ACTIFS_AUTOMATIQUES, TRAITES_RECEMMENT),
        Map.of(CLE_AUTOMATIQUES, automatiques()),
        (rs, _) ->
            new ReponseSignalements.Totaux(
                rs.getLong("a_traiter"), rs.getLong(CLE_AUTOMATIQUES), rs.getLong("traites")));
  }

  private static Set<String> automatiques() {
    return ActionsSignalement.typesAutomatiques();
  }

  private static EntreeSignalement lire(final ResultSet rs) throws SQLException {
    return new EntreeSignalement(
        rs.getString("categorie"),
        rs.getString("id"),
        rs.getString("type"),
        new EntreeSignalement.EntiteSignalee(
            rs.getString("entite_type"), rs.getString("entite_id"), rs.getString("entite_nom")),
        rs.getString("confiance"),
        instant(rs, "detecte_le"),
        rs.getString("details"),
        rs.getString("autre_salle_nom") != null
            ? new EntreeSignalement.EntiteSignalee(
                "salle", rs.getString("autre_salle_id"), rs.getString("autre_salle_nom"))
            : null,
        null,
        rs.getString("resolution") != null
            ? new EntreeSignalement.DecisionPrise(
                rs.getString("resolution"), rs.getString("motif"), instant(rs, "prise_le"))
            : null);
  }

  private static Instant instant(final ResultSet rs, final String colonne) throws SQLException {
    final OffsetDateTime valeur = rs.getObject(colonne, OffsetDateTime.class);
    return valeur != null ? valeur.toInstant() : null;
  }
}
