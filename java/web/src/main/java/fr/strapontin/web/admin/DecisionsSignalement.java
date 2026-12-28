/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import fr.strapontin.sources.http.TypesJson;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Journal des décisions prises sur les signalements : ce qui a été fait,
 * pourquoi, et l'état d'avant, qui permet de revenir en arrière.
 * @since 3.2.9
 * @author Kwaite
 */
@Component
class DecisionsSignalement {

  /** Donnée corrigée. */
  /* package-private : utilisé par les services de traitement (même package). */
  static final String CORRIGEE = "corrigee";

  /** Anomalie écartée avec un motif, sans correction. */
  /* package-private : utilisé par les services de traitement (même package). */
  static final String ECARTEE = "ecartee";

  private static final String CLE_ID = "id";
  private static final String CLE_AVANT = "avant";
  private static final String CLE_SALLES = "salles";
  private static final String CLE_FICHES = "fiches";

  private final NamedParameterJdbcTemplate jdbc;
  private final ObjectMapper objectMapper;
  private final LogAdminService logAdminService;

  /* package-private : instancié par Spring et les tests du package. */
  DecisionsSignalement(
      final NamedParameterJdbcTemplate jdbc,
      final ObjectMapper objectMapper,
      final LogAdminService logAdminService) {
    this.jdbc = jdbc;
    this.objectMapper = objectMapper;
    this.logAdminService = logAdminService;
  }

  /**
   * Lit un signalement encore actif, verrouillé jusqu'à la fin de la
   * transaction : deux décisions simultanées ne s'appliquent pas toutes deux.
   * @param id identifiant du signalement
   * @return le signalement, vide s'il est inconnu ou déjà traité
   */
  /* package-private : appelé par les services de traitement (même package). */
  Optional<SignalementActif> lire(final long id) {
    return jdbc
        .query(
            "SELECT id, type, entite_type, entite_id, COALESCE(details, '{}')::text AS details"
                + " FROM signalements_matching WHERE id = :id AND resolu_le IS NULL FOR UPDATE",
            Map.of(CLE_ID, id),
            (rs, _) ->
                new SignalementActif(
                    rs.getLong(CLE_ID),
                    rs.getString("type"),
                    rs.getString("entite_type"),
                    rs.getObject("entite_id", UUID.class),
                    objectMapper.readValue(rs.getString("details"), TypesJson.TABLE_JACKSON)))
        .stream()
        .findFirst();
  }

  /**
   * État des salles et des fiches avant une décision.
   * @param salles salles que la décision va modifier
   * @param fiches fiches que la décision va modifier
   * @return état sérialisé en JSON, à passer à {@link #clore}
   */
  /* package-private : appelé par les services de traitement (même package). */
  String instantane(final Collection<UUID> salles, final Collection<UUID> fiches) {
    return jdbc.queryForObject(
        """
        SELECT jsonb_build_object(
          'salles', (SELECT COALESCE(jsonb_agg(jsonb_build_object(
              'id', id, 'latitude', latitude, 'longitude', longitude,
              'origine_position', origine_position, 'position_admin_le', position_admin_le,
              'ville', ville, 'ville_admin_le', ville_admin_le,
              'dept', dept, 'dept_admin_le', dept_admin_le,
              'wikidata_id', wikidata_id, 'wikidata_ecartes', wikidata_ecartes,
              'nom_affiche', nom_affiche, 'plusieurs_scenes', plusieurs_scenes)), '[]')
            FROM salles WHERE id = ANY(CAST(:salles AS uuid[]))),
          'fiches', (SELECT COALESCE(jsonb_agg(jsonb_build_object(
              'id', id, 'ville', ville, 'dept', dept, 'statut', statut, 'annule_le', annule_le,
              'decision_admin', decision_admin, 'decision_admin_le', decision_admin_le,
              'absences_consecutives', absences_consecutives,
              'absence_detectee_le', absence_detectee_le,
              'suppression_suggeree_le', suppression_suggeree_le,
              'maintenu_le', maintenu_le)), '[]')
            FROM evenements WHERE id = ANY(CAST(:fiches AS uuid[]))))::text
        """,
        Map.of(CLE_SALLES, enTexte(salles), CLE_FICHES, enTexte(fiches)),
        String.class);
  }

  /**
   * État d'avant d'une décision qui ne porte ni sur une salle ni sur une fiche.
   * @param valeurs clés lues par {@link RestaurationDecision}
   * @return état sérialisé en JSON
   */
  /* package-private : appelé par les services de traitement (même package). */
  String etat(final Map<String, String> valeurs) {
    return objectMapper.writeValueAsString(valeurs);
  }

  // Réduit à ce que la décision a changé : l'annuler laisse intact le reste.
  private String valeursChangees(final String avant) {
    if (avant == null) {
      return null;
    }
    final Map<String, Object> etat = objectMapper.readValue(avant, TypesJson.TABLE_JACKSON);
    if (!etat.containsKey(CLE_SALLES)) {
      return avant;
    }
    final Map<String, Object> apres =
        objectMapper.readValue(
            instantane(identifiants(etat, CLE_SALLES), identifiants(etat, CLE_FICHES)),
            TypesJson.TABLE_JACKSON);
    return objectMapper.writeValueAsString(
        Map.of(
            CLE_SALLES, lignesChangees(etat, apres, CLE_SALLES),
            CLE_FICHES, lignesChangees(etat, apres, CLE_FICHES)));
  }

  private static List<Map<String, Object>> lignesChangees(
      final Map<String, Object> avant, final Map<String, Object> apres, final String genre) {
    final Map<Object, Map<String, Object>> nouvelles = new HashMap<>();
    lignes(apres, genre).forEach(ligne -> nouvelles.put(ligne.get(CLE_ID), ligne));
    final List<Map<String, Object>> changees = new ArrayList<>();
    for (final Map<String, Object> ligne : lignes(avant, genre)) {
      final Map<String, Object> nouvelle = nouvelles.getOrDefault(ligne.get(CLE_ID), Map.of());
      final Map<String, Object> reduite = new HashMap<>(ligne);
      reduite.entrySet().removeIf(e -> Objects.equals(e.getValue(), nouvelle.get(e.getKey())));
      if (!reduite.isEmpty()) {
        reduite.put(CLE_ID, ligne.get(CLE_ID));
        changees.add(reduite);
      }
    }
    return changees;
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> lignes(
      final Map<String, Object> etat, final String genre) {
    return (List<Map<String, Object>>) etat.get(genre);
  }

  private static List<UUID> identifiants(final Map<String, Object> etat, final String genre) {
    return lignes(etat, genre).stream()
        .map(ligne -> UUID.fromString((String) ligne.get(CLE_ID)))
        .toList();
  }

  /**
   * Clôt un signalement avec la décision prise.
   * @param signalement signalement traité
   * @param resolution {@link #CORRIGEE} ou {@link #ECARTEE}
   * @param motif ce qui a été décidé, en clair
   * @param avant état d'avant, ou {@code null} si rien n'est à restaurer
   */
  /* package-private : appelé par les services de traitement (même package). */
  void clore(
      final SignalementActif signalement,
      final String resolution,
      final String motif,
      final String avant) {
    jdbc.update(
        """
        UPDATE signalements_matching SET resolu_le = now(), resolution = :resolution,
          motif = :motif, avant = CAST(:avant AS jsonb),
          resolu_manuellement = (:resolution = 'ecartee')
        WHERE id = :id
        """,
        parametres(signalement, resolution, motif, valeursChangees(avant)));
    journaliser(signalement, resolution, motif);
  }

  /**
   * Consigne une décision partielle : le signalement reste actif, la décision
   * est consultable et annulable à part.
   */
  /* package-private : appelé par les services de traitement (même package). */
  void consigner(
      final SignalementActif signalement,
      final String resolution,
      final String motif,
      final String avant) {
    jdbc.update(
        """
        INSERT INTO signalements_matching
          (type, entite_type, entite_id, confiance, details, detecte_le, resolu_le, resolution,
           motif, avant)
        VALUES (:type, :entiteType, CAST(:entiteId AS uuid), 'moyenne', CAST(:details AS jsonb),
                now(), now(), :resolution, :motif, CAST(:avant AS jsonb))
        """,
        parametres(signalement, resolution, motif, valeursChangees(avant))
            .addValue("type", signalement.type())
            .addValue("entiteType", signalement.entiteType())
            .addValue("entiteId", signalement.entiteId().toString())
            .addValue("details", objectMapper.writeValueAsString(signalement.details())));
    journaliser(signalement, resolution, motif);
  }

  /**
   * Annule une décision : restaure l'état d'avant et rouvre le signalement.
   * @param id identifiant du signalement traité
   * @return {@code false} si aucune décision ne porte cet identifiant
   */
  @Transactional
  /* package-private : appelé par SignalementsAdminService (même package). */
  boolean annuler(final long id) {
    final List<String> etats =
        jdbc.queryForList(
            "SELECT COALESCE(avant, '{}')::text FROM signalements_matching"
                + " WHERE id = :id AND resolution IS NOT NULL FOR UPDATE",
            Map.of(CLE_ID, id),
            String.class);
    if (etats.isEmpty()) {
      return false;
    }
    final Map<String, Object> params = Map.of(CLE_ID, id, CLE_AVANT, etats.getFirst());
    ControleAnnulation.verifier(jdbc, params);
    RestaurationDecision.restaurer(jdbc, params);
    rouvrir(params);
    logAdminService.logAdmin(
        "info", "admin", "décision sur un signalement annulée", Map.of("signalementId", id));
    return true;
  }

  private void rouvrir(final Map<String, Object> params) {
    final int rouverts =
        jdbc.update(
            """
            UPDATE signalements_matching sm SET resolu_le = NULL, resolution = NULL, motif = NULL,
              avant = NULL, resolu_manuellement = false
            WHERE sm.id = :id
              AND sm.type NOT IN ('contamination_salle', 'doublon_salle', 'necessite_intervention')
              AND NOT EXISTS (SELECT 1 FROM signalements_matching a
                              WHERE a.type = sm.type AND a.entite_id = sm.entite_id
                                AND a.resolu_le IS NULL)
            """,
            params);
    // Déjà actif ailleurs (décision partielle, mécanisme établi).
    if (rouverts == 0) {
      jdbc.update("DELETE FROM signalements_matching WHERE id = :id", params);
    }
  }

  private void journaliser(
      final SignalementActif signalement, final String resolution, final String motif) {
    logAdminService.logAdmin(
        "info",
        "admin",
        CORRIGEE.equals(resolution) ? "signalement corrigé" : "signalement écarté",
        Map.of(
            "signalementId",
            signalement.id(),
            "type",
            signalement.type(),
            "entiteId",
            signalement.entiteId().toString(),
            "motif",
            motif));
  }

  private static MapSqlParameterSource parametres(
      final SignalementActif signalement,
      final String resolution,
      final String motif,
      final String avant) {
    return new MapSqlParameterSource()
        .addValue(CLE_ID, signalement.id())
        .addValue("resolution", resolution)
        .addValue("motif", motif)
        .addValue(CLE_AVANT, avant);
  }

  private static String[] enTexte(final Collection<UUID> ids) {
    return ids.stream().map(UUID::toString).toArray(String[]::new);
  }
}
