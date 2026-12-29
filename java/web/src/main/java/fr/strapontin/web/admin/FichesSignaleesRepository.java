/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import fr.strapontin.web.admin.RequeteDecisionFiches.Decision;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

/**
 * Lecture et mise à jour des fiches d'un signalement. Lit {@code evenements} :
 * la vue {@code concerts} ne montre plus une fiche écartée.
 * @since 3.2.9
 * @author Kwaite
 */
@Repository
class FichesSignaleesRepository {

  /** Lectures sans la fiche à partir desquelles elle est dite non renvoyée. */
  /* package-private : même seuil que le contrôle du worker, vérifié par test. */
  static final int SEUIL_ABSENCES = 5;

  private static final String SELECTION =
      """
      SELECT e.id, o.artiste, e.date, e.heure, COALESCE(o.salle, s.nom) AS salle,
             COALESCE(e.ville, s.ville) AS ville, o.lue_le, e.absences_consecutives AS absences,
             COALESCE(o.liens, '[]')::text AS liens
      FROM evenements e
      LEFT JOIN salles s ON s.id = e.salle_id
      LEFT JOIN LATERAL (
        SELECT (array_agg(b.artiste_brut ORDER BY b.updated_at DESC))[1] AS artiste,
               (array_agg(b.salle_brut ORDER BY b.updated_at DESC))[1] AS salle,
               max(b.updated_at) AS lue_le,
               jsonb_agg(jsonb_build_object('source', b.source, 'url', b.url)
                         ORDER BY b.updated_at DESC) FILTER (WHERE b.url ~ '^https?://') AS liens
        FROM observations b WHERE b.evenement_id = e.id) o ON true
      """;

  private static final Map<Decision, String> MISES_A_JOUR =
      Map.of(
          Decision.ANNULER,
          "statut = 'cancelled', annule_le = COALESCE(annule_le, now()),"
              + " decision_admin = 'annulee', decision_admin_le = now(),"
              + " suppression_suggeree_le = NULL",
          Decision.ECARTER,
          "statut = 'cancelled', annule_le = COALESCE(annule_le, now()),"
              + " decision_admin = 'ecartee', decision_admin_le = now(),"
              + " suppression_suggeree_le = NULL",
          Decision.MAINTENIR,
          "maintenu_le = now(),"
              + " statut = CASE WHEN statut = 'cancelled' THEN 'onsale' ELSE statut END,"
              + " absences_consecutives = 0, absence_detectee_le = NULL,"
              + " suppression_suggeree_le = NULL");

  private final NamedParameterJdbcTemplate jdbc;
  private final ObjectMapper objectMapper;

  /* package-private : instancié par Spring et les tests du package. */
  FichesSignaleesRepository(
      final NamedParameterJdbcTemplate jdbc, final ObjectMapper objectMapper) {
    this.jdbc = jdbc;
    this.objectMapper = objectMapper;
  }

  /* package-private : appelé par FichesSignaleesService (même package). */
  List<FicheSignalee> parIdentifiants(final Collection<UUID> ids) {
    return jdbc.query(
        SELECTION + " WHERE e.id IN (:ids) ORDER BY e.date, e.heure, e.id",
        Map.of("ids", ids),
        (rs, _) -> lire(rs));
  }

  /* package-private : appelé par FichesSignaleesService (même package). */
  List<FicheSignalee> enAbsence(final UUID salleId) {
    return jdbc.query(
        SELECTION
            + " WHERE e.salle_id = :salle AND e.date >= CURRENT_DATE AND e.maintenu_le IS NULL"
            + " AND e.statut IS DISTINCT FROM 'cancelled' AND e.absences_consecutives >= :seuil"
            + " ORDER BY e.date, e.heure, e.id",
        Map.of("salle", salleId, "seuil", SEUIL_ABSENCES),
        (rs, _) -> lire(rs));
  }

  /* package-private : appelé par FichesSignaleesService (même package). */
  void appliquer(final Decision decision, final Collection<UUID> fiches) {
    jdbc.update(
        "UPDATE evenements SET " + MISES_A_JOUR.get(decision) + " WHERE id IN (:fiches)",
        Map.of("fiches", fiches));
  }

  private FicheSignalee lire(final ResultSet rs) throws SQLException {
    final OffsetDateTime lueLe = rs.getObject("lue_le", OffsetDateTime.class);
    final int absences = rs.getInt("absences");
    return new FicheSignalee(
        rs.getObject("id", UUID.class),
        rs.getString("artiste"),
        rs.getObject("date", LocalDate.class),
        rs.getObject("heure", LocalTime.class),
        rs.getString("salle"),
        rs.getString("ville"),
        lueLe != null ? lueLe.toInstant() : null,
        absences,
        absences >= SEUIL_ABSENCES,
        List.of(objectMapper.readValue(rs.getString("liens"), FicheSignalee.Lien[].class)));
  }
}
