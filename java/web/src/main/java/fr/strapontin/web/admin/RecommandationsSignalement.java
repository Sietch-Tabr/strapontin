/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import fr.strapontin.sources.http.TypesJson;
import fr.strapontin.web.admin.EntreeSignalement.Recommandation;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Correction recommandée d'un signalement, avec la preuve qui la justifie,
 * seulement quand les données la désignent.
 * @since 3.2.9
 * @author Kwaite
 */
@Component
class RecommandationsSignalement {

  private static final Set<String> TYPES_PAIRE =
      Set.of(
          "creneau_double_meme_source",
          "seance_dans_deux_salles",
          "seance_site_et_billetterie",
          "produit_eventim_double");
  private static final Map<String, String> FICHES_ERRONEES =
      Map.of(
          "date_festival_ecartee",
          "Le produit Eventim de cette date n'est plus retenu pour cet artiste.",
          "date_origine_report",
          "Ticketmaster a déplacé cette séance : seule l'autre billetterie publie encore cette"
              + " date.");
  private static final int CRENEAUX_PLUSIEURS_SCENES = 2;
  private static final DateTimeFormatter JOUR =
      DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(ZoneId.of("Europe/Paris"));
  private static final String ECARTER = RequeteDecisionFiches.Decision.ECARTER.name();
  private static final String CLE_IDS = "ids";
  private static final String CLE_SEUIL = "seuil";

  private final NamedParameterJdbcTemplate jdbc;
  private final ObjectMapper objectMapper;

  /* package-private : instancié par Spring et les tests du package. */
  RecommandationsSignalement(
      final NamedParameterJdbcTemplate jdbc, final ObjectMapper objectMapper) {
    this.jdbc = jdbc;
    this.objectMapper = objectMapper;
  }

  /**
   * @param entrees signalements à traiter d'une page
   * @return les mêmes, complétés de leur recommandation s'il y en a une
   */
  /* package-private : appelé par SignalementsAdminService (même package). */
  List<EntreeSignalement> ajouter(final List<EntreeSignalement> entrees) {
    final Map<String, Recommandation> parId = new HashMap<>();
    parId.putAll(pourLesPaires(identifiants(entrees, TYPES_PAIRE)));
    parId.putAll(pourLesAbsences(identifiants(entrees, Set.of("salle_fiches_en_absence"))));
    return entrees.stream().map(e -> e.avec(parId.getOrDefault(e.id(), pour(e)))).toList();
  }

  private static List<Long> identifiants(
      final List<EntreeSignalement> entrees, final Set<String> types) {
    return entrees.stream()
        .filter(e -> types.contains(e.type()))
        .map(e -> Long.valueOf(e.id()))
        .toList();
  }

  private Recommandation pour(final EntreeSignalement entree) {
    if (FICHES_ERRONEES.containsKey(entree.type())) {
      return new Recommandation(
          ECARTER, List.of(entree.entite().id()), FICHES_ERRONEES.get(entree.type()));
    }
    return "ville_salle_divergente".equals(entree.type()) && entree.details() != null
        ? communeARetenir(objectMapper.readValue(entree.details(), TypesJson.TABLE_JACKSON))
        : null;
  }

  private static Recommandation communeARetenir(final Map<String, Object> details) {
    final Object salle = details.get("codePostalSalle");
    final Object position = details.get("codePostalPosition");
    if (salle == null || position == null) {
      return null;
    }
    final boolean confirmee = salle.equals(position);
    final Object retenue = details.get(confirmee ? "communeCalculee" : "ville");
    return retenue == null
        ? null
        : new Recommandation(
            ActionsSignalement.COMMUNE,
            List.of(retenue.toString()),
            confirmee
                ? "Le code postal publié (" + salle + ") est celui de la position."
                : "Le code postal publié ("
                    + salle
                    + ") n'est pas celui de la position ("
                    + position
                    + ").");
  }

  private Map<String, Recommandation> pourLesPaires(final List<Long> ids) {
    final Map<String, Recommandation> resultat = new HashMap<>();
    if (ids.isEmpty()) {
      return resultat;
    }
    jdbc.query(
        """
        SELECT sm.id, sm.type, e.id AS a, j.id AS b, e.absences_consecutives AS absences_a,
               j.absences_consecutives AS absences_b,
               (SELECT max(o.updated_at) FROM observations o WHERE o.evenement_id = e.id) AS lue_a,
               (SELECT max(o.updated_at) FROM observations o WHERE o.evenement_id = j.id) AS lue_b,
               (SELECT count(*) FROM signalements_matching x JOIN evenements ex ON ex.id = x.entite_id
                WHERE x.type = 'creneau_double_meme_source' AND x.resolu_le IS NULL
                  AND ex.salle_id = e.salle_id) AS creneaux
        FROM signalements_matching sm
        JOIN evenements e ON e.id = sm.entite_id
        JOIN evenements j ON j.id = CAST(sm.details ->> 'jumeau' AS uuid)
        WHERE sm.id IN (:ids)
        """,
        Map.of(CLE_IDS, ids),
        rs -> {
          final Recommandation recommandation = pourUnePaire(rs);
          if (recommandation != null) {
            resultat.put(rs.getString("id"), recommandation);
          }
        });
    return resultat;
  }

  private static Recommandation pourUnePaire(final ResultSet rs) throws SQLException {
    final boolean premiere = uneSeuleManque(rs, "absences_a", "absences_b");
    if (premiere || uneSeuleManque(rs, "absences_b", "absences_a")) {
      final OffsetDateTime lue = rs.getObject(premiere ? "lue_a" : "lue_b", OffsetDateTime.class);
      return new Recommandation(
          ECARTER,
          List.of(rs.getString(premiere ? "a" : "b")),
          "Sa billetterie ne renvoie plus l'une des deux fiches"
              + (lue != null ? ", lue pour la dernière fois le " + JOUR.format(lue) : "")
              + ", et renvoie encore l'autre.");
    }
    final long creneaux = rs.getLong("creneaux");
    return "creneau_double_meme_source".equals(rs.getString("type"))
            && creneaux >= CRENEAUX_PLUSIEURS_SCENES
        ? new Recommandation(
            ActionsSignalement.PLUSIEURS_SCENES,
            List.of(),
            creneaux + " créneaux de cette salle portent deux spectacles à la même heure.")
        : null;
  }

  private static boolean uneSeuleManque(
      final ResultSet rs, final String manquante, final String renvoyee) throws SQLException {
    return rs.getInt(manquante) >= FichesSignaleesRepository.SEUIL_ABSENCES
        && rs.getInt(renvoyee) == 0;
  }

  private Map<String, Recommandation> pourLesAbsences(final List<Long> ids) {
    final Map<String, Recommandation> resultat = new HashMap<>();
    if (ids.isEmpty()) {
      return resultat;
    }
    jdbc.query(
        """
        SELECT sm.id, count(*) FILTER (WHERE e.absences_consecutives = 0) AS vues,
               string_agg(e.id::text, ',') FILTER (
                 WHERE e.absences_consecutives >= :seuil AND e.maintenu_le IS NULL) AS absentes
        FROM signalements_matching sm
        JOIN evenements e ON e.salle_id = sm.entite_id AND e.date >= CURRENT_DATE
          AND e.statut IS DISTINCT FROM 'cancelled'
        WHERE sm.id IN (:ids)
        GROUP BY sm.id
        """,
        Map.of(CLE_IDS, ids, CLE_SEUIL, FichesSignaleesRepository.SEUIL_ABSENCES),
        rs -> {
          final String absentes = rs.getString("absentes");
          if (absentes != null) {
            resultat.put(
                rs.getString("id"),
                pourUneSalle(Arrays.asList(absentes.split(",")), rs.getLong("vues")));
          }
        });
    return resultat;
  }

  private static Recommandation pourUneSalle(final List<String> absentes, final long vues) {
    return vues > 0
        ? new Recommandation(
            RequeteDecisionFiches.Decision.ANNULER.name(),
            absentes,
            "La billetterie renvoie encore des fiches de cette salle ("
                + vues
                + "), mais plus celles-ci ("
                + absentes.size()
                + ").")
        : new Recommandation(
            RequeteDecisionFiches.Decision.MAINTENIR.name(),
            absentes,
            "Plus aucune fiche de cette salle n'est renvoyée : elle vend sans doute sur sa propre"
                + " billetterie.");
  }
}
