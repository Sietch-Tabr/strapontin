/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.persister;

import fr.strapontin.core.CorrespondanceArtiste;
import fr.strapontin.core.TitresDeSpectacle;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Créneaux d'une salle occupés par deux fiches seulement, l'une lue sur le site
 * de la salle, l'autre chez une billetterie : la même séance, sauf indice
 * contraire. Règle unique de la fusion nocturne et du contrôle qui signale les
 * paires non tranchées.
 * @since 3.2.9
 * @author Kwaite
 */
public final class PairesSiteBilletterie {

  // Les paires elles-mêmes ne font pas d'une salle un lieu à plusieurs scènes : une
  // série sous deux titres y suffirait.
  private static final String SQL =
      """
      WITH ev AS (
        SELECT e.id, e.salle_id, e.date, e.heure, e.artiste_norm, e.artiste_id,
               e.absences_consecutives < :seuilAbsences AS vivante,
               e.maintenu_le IS NOT NULL AS maintenue,
               bool_and(o.source = 'site_salle') AS site_seul,
               bool_or(o.source = 'site_salle') AS vue_par_site
        FROM evenements e JOIN observations o ON o.evenement_id = e.id
        WHERE e.date >= CURRENT_DATE AND e.salle_id IS NOT NULL AND e.heure IS NOT NULL
          AND e.statut IS DISTINCT FROM 'cancelled'
        GROUP BY e.id),
      creneaux AS (
        SELECT salle_id, date, heure,
               count(*) FILTER (WHERE vivante) AS vivantes,
               count(*) = 2 AND count(*) FILTER (WHERE site_seul) = 1
                 AND count(*) FILTER (WHERE NOT vue_par_site) = 1 AS paire,
               (array_agg(id) FILTER (WHERE site_seul))[1] AS site,
               (array_agg(id) FILTER (WHERE NOT vue_par_site))[1] AS billetterie,
               min(artiste_norm) FILTER (WHERE site_seul) AS titre_site,
               min(artiste_norm) FILTER (WHERE NOT vue_par_site) AS titre_billetterie,
               count(DISTINCT artiste_id) > 1 AS artistes_divergents,
               bool_and(vivante) AND NOT bool_or(maintenue) AS fusionnable
        FROM ev GROUP BY salle_id, date, heure),
      plusieurs_scenes AS (
        SELECT salle_id FROM creneaux WHERE NOT paire AND vivantes >= 2
        GROUP BY salle_id HAVING count(*) >= :seuilCreneaux)
      SELECT c.site, c.billetterie, s.nom AS salle, CAST(c.date AS text) AS date,
             CAST(c.heure AS text) AS heure, c.titre_site, c.titre_billetterie,
             c.fusionnable AND NOT c.artistes_divergents AS fusionnable,
             s.plusieurs_scenes AS declaree,
             count(*) OVER (PARTITION BY c.salle_id, c.titre_site, c.titre_billetterie) > 1
               AS serie,
             EXISTS (SELECT 1 FROM plusieurs_scenes p WHERE p.salle_id = c.salle_id) AS deduite
      FROM creneaux c JOIN salles s ON s.id = c.salle_id
      WHERE c.paire AND\
      """
          + SalleFiable.condition("s")
          + " ORDER BY c.date, c.heure, c.site";

  private final NamedParameterJdbcTemplate jdbc;

  /** Conclusion tirée d'une paire. */
  public enum Verdict {
    /** Une seule séance sous deux publications. */
    MEME_SEANCE,
    /** Deux spectacles d'un lieu déclaré à plusieurs scènes. */
    SEANCES_DISTINCTES,
    /** À trancher par l'administrateur. */
    INDECISE
  }

  /**
   * Paire d'un créneau ; {@code site} et {@code billetterie} sont les fiches.
   */
  public record Paire(
      UUID site,
      UUID billetterie,
      String salle,
      String date,
      String heure,
      String titreSite,
      String titreBilletterie,
      Verdict verdict) {}

  /**
   * @param jdbc accès JDBC
   */
  public PairesSiteBilletterie(final NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * @return paires à venir des salles sans contamination connue, avec leur verdict
   */
  public List<Paire> lister() {
    return jdbc.query(
        SQL,
        Map.of(
            "seuilAbsences",
            FusionEvenementsArtisteService.SEUIL_ABSENCES_FICHE_PERIMEE,
            "seuilCreneaux",
            FusionSeancesDeuxSourcesService.SEUIL_CRENEAUX_SALLE_MULTIPLE),
        (rs, _) -> {
          final String titreSite = rs.getString("titre_site");
          final String titreBilletterie = rs.getString("titre_billetterie");
          return new Paire(
              rs.getObject("site", UUID.class),
              rs.getObject("billetterie", UUID.class),
              rs.getString("salle"),
              rs.getString("date"),
              rs.getString("heure"),
              titreSite,
              titreBilletterie,
              verdict(
                  rs.getBoolean("fusionnable"),
                  rs.getBoolean("declaree"),
                  rs.getBoolean("serie") && !rs.getBoolean("deduite"),
                  memeIntitule(titreSite, titreBilletterie)));
        });
  }

  // Deux titres sans rapport ne désignent une même séance qu'en série : une
  // rencontre isolée peut réunir deux spectacles.
  private static Verdict verdict(
      final boolean fusionnable,
      final boolean plusieursScenesDeclarees,
      final boolean serieDUnSeulSpectacle,
      final boolean memeIntitule) {
    if (plusieursScenesDeclarees && !memeIntitule) {
      return Verdict.SEANCES_DISTINCTES;
    }
    if (fusionnable && (memeIntitule || serieDUnSeulSpectacle)) {
      return Verdict.MEME_SEANCE;
    }
    return Verdict.INDECISE;
  }

  // Un nom d'un seul mot (« HK ») est accepté ici : la salle, le jour et l'heure
  // sont déjà les mêmes.
  private static boolean memeIntitule(final String titreA, final String titreB) {
    return titreA.startsWith(titreB + " ")
        || titreB.startsWith(titreA + " ")
        || CorrespondanceArtiste.estDoublonArtiste(titreA, titreB)
        || TitresDeSpectacle.sontVariantes(titreA, titreB);
  }
}
