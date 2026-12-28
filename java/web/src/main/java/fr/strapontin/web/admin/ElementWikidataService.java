/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Élément Wikidata douteux d'une salle : l'administrateur le confirme ou
 * l'écarte ; un élément écarté n'est plus jamais rattaché à la salle.
 * @since 3.2.9
 * @author Kwaite
 */
@Service
public class ElementWikidataService {

  private static final String TYPE_POSITION = "position_wikidata_incoherente";
  private static final String CLE_SALLE = "salle";
  private static final String CLE_ELEMENT = "element";

  private final NamedParameterJdbcTemplate jdbc;
  private final DecisionsSignalement decisions;
  private final FermetureSignalementsCorriges fermeture;

  /* package-private : instancié par Spring et les tests du package. */
  ElementWikidataService(
      final NamedParameterJdbcTemplate jdbc,
      final DecisionsSignalement decisions,
      final FermetureSignalementsCorriges fermeture) {
    this.jdbc = jdbc;
    this.decisions = decisions;
    this.fermeture = fermeture;
  }

  /**
   * Confirme que l'élément désigne bien la salle.
   * @param id identifiant du signalement
   * @return {@code false} si le signalement est inconnu, traité ou d'un autre type
   */
  @Transactional
  public boolean confirmer(final long id) {
    final Optional<SignalementActif> lu =
        decisions
            .lire(id)
            .filter(s -> ActionsSignalement.permet(s.type(), ActionsSignalement.CONFIRMER_ELEMENT));
    if (lu.isEmpty() || element(lu.get()) == null) {
      return false;
    }
    final UUID salle = lu.get().entiteId();
    final String avant = decisions.instantane(List.of(salle), List.of());
    if (TYPE_POSITION.equals(lu.get().type())) {
      // La position de l'élément est la bonne : les lieux publiés ne la contestent plus.
      jdbc.update(
          "UPDATE salles SET origine_position = 'administrateur', position_admin_le = now()"
              + " WHERE id = :salle",
          Map.of(CLE_SALLE, salle));
    } else {
      // Position effacée : le contrôle nocturne pose celle de l'élément confirmé.
      jdbc.update(
          "UPDATE salles SET wikidata_id = :element, latitude = NULL, longitude = NULL,"
              + " origine_position = NULL, position_admin_le = NULL,"
              + " wikidata_ecartes = array_remove(wikidata_ecartes, :element)"
              + " WHERE id = :salle",
          Map.of(CLE_SALLE, salle, CLE_ELEMENT, element(lu.get())));
    }
    decisions.clore(
        lu.get(),
        DecisionsSignalement.CORRIGEE,
        "Élément Wikidata " + element(lu.get()) + " confirmé",
        avant);
    return true;
  }

  /**
   * Aligne la position de la salle sur celle de l'élément, relevée par le
   * signalement ; elle est ensuite réalignée chaque nuit.
   * @param id identifiant du signalement
   * @return {@code false} si le signalement est inconnu, traité ou sans position
   */
  @Transactional
  public boolean aligner(final long id) {
    final Optional<SignalementActif> lu =
        decisions
            .lire(id)
            .filter(s -> ActionsSignalement.permet(s.type(), ActionsSignalement.ALIGNER))
            .filter(s -> s.detail("latitudeWikidata") != null);
    if (lu.isEmpty()) {
      return false;
    }
    final UUID salle = lu.get().entiteId();
    final String avant = decisions.instantane(List.of(salle), List.of());
    jdbc.update(
        "UPDATE salles SET latitude = :latitude, longitude = :longitude,"
            + " origine_position = 'wikidata', position_admin_le = NULL WHERE id = :salle",
        Map.of(
            CLE_SALLE,
            salle,
            "latitude",
            Double.valueOf(lu.get().detail("latitudeWikidata")),
            "longitude",
            Double.valueOf(lu.get().detail("longitudeWikidata"))));
    decisions.clore(
        lu.get(), DecisionsSignalement.CORRIGEE, "Position alignée sur Wikidata", avant);
    return true;
  }

  /**
   * Écarte l'élément : la salle le perd avec ce qu'il lui avait apporté, et
   * reprend la position publiée par une billetterie.
   * @param id identifiant du signalement
   * @return {@code false} si le signalement est inconnu, traité ou d'un autre type
   */
  @Transactional
  public boolean ecarter(final long id) {
    final Optional<SignalementActif> lu =
        decisions
            .lire(id)
            .filter(s -> ActionsSignalement.permet(s.type(), ActionsSignalement.ECARTER_ELEMENT));
    if (lu.isEmpty() || element(lu.get()) == null) {
      return false;
    }
    final Map<String, Object> params =
        Map.of(CLE_SALLE, lu.get().entiteId(), CLE_ELEMENT, element(lu.get()));
    final String avant = decisions.instantane(List.of(lu.get().entiteId()), List.of());
    jdbc.update(
        """
        UPDATE salles s SET wikidata_id = NULL, nom_affiche = NULL,
          latitude = CASE WHEN s.origine_position = 'wikidata' THEN lieu.latitude ELSE s.latitude END,
          longitude = CASE WHEN s.origine_position = 'wikidata' THEN lieu.longitude
                           ELSE s.longitude END,
          origine_position = CASE WHEN s.origine_position <> 'wikidata' THEN s.origine_position
                                  WHEN lieu.latitude IS NOT NULL THEN 'sources' END
        FROM (SELECT 1) un LEFT JOIN LATERAL (
          SELECT ss.latitude, ss.longitude FROM salle_sources ss
          WHERE ss.salle_id = :salle AND ss.latitude IS NOT NULL
          ORDER BY ss.source, ss.identifiant_externe LIMIT 1) lieu ON true
        WHERE s.id = :salle AND s.wikidata_id = :element
        """,
        params);
    jdbc.update(
        "UPDATE salles SET wikidata_ecartes = array_append("
            + "array_remove(wikidata_ecartes, :element), :element) WHERE id = :salle",
        params);
    decisions.clore(
        lu.get(),
        DecisionsSignalement.CORRIGEE,
        "Élément Wikidata " + element(lu.get()) + " écarté",
        avant);
    fermeture.fermer();
    return true;
  }

  // Élément nommé par le signalement, sinon celui que porte la salle.
  private String element(final SignalementActif signalement) {
    final String signale = signalement.detail("wikidataId");
    if (signale != null) {
      return signale;
    }
    return jdbc
        .queryForList(
            "SELECT wikidata_id FROM salles WHERE id = :salle AND wikidata_id IS NOT NULL",
            Map.of(CLE_SALLE, signalement.entiteId()),
            String.class)
        .stream()
        .findFirst()
        .orElse(null);
  }
}
