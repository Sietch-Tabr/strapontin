/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.persister;

import fr.strapontin.core.CorrespondanceArtiste;
import fr.strapontin.core.Normalisation;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Corrige un artiste corrompu déjà persisté en s'ancrant sur
 * l'identité de l'URL (détail : CLAUDE.md, Fiches package/VIP).
 * @since 2.9.1
 * @author Kwaite
 */
final class CorrecteurArtisteParUrl {

  private static final Logger LOG = LoggerFactory.getLogger(CorrecteurArtisteParUrl.class);

  // Séparateurs de string_agg, absents de tout nom réel.
  private static final String SEPARATEUR_NOMS = "\u001e";
  private static final String SEPARATEUR_SOURCE = "\u001f";

  private final NamedParameterJdbcTemplate jdbc;
  private final FusionEvenementsArtisteService fusion;

  /* package-private : instancié uniquement par ReconciliateurArtistes (même
   * package). */
  CorrecteurArtisteParUrl(
      final NamedParameterJdbcTemplate jdbc, final FusionEvenementsArtisteService fusion) {
    this.jdbc = jdbc;
    this.fusion = fusion;
  }

  /**
   * Corrige un artiste corrompu en s'ancrant sur l'URL de l'événement
   * (détail : CLAUDE.md, Fiches package/VIP). Une variante du nom entrant,
   * un nom qui le prolonge ou que publie une autre source est gardé.
   * @param lot concerts après résolution des identités sources
   */
  /* package-private : appelé par ReconciliateurArtistes (même package). */
  void corrigerParUrl(final List<ValeurConcert> lot) {
    final List<ValeurConcert> candidats =
        lot.stream()
            .filter(c ->
                c.url() != null
                    && !EligibiliteResolutionDeezer.estEligible(c.classification(), c.source()))
            .toList();
    if (candidats.isEmpty()) {
      return;
    }

    final List<String> urls = candidats.stream().map(ValeurConcert::url).distinct().toList();
    final List<Map<String, Object>> existants =
        jdbc.queryForList(
            "SELECT o.url AS url, MIN(e.artiste_norm) AS artiste_norm,"
                + " COUNT(DISTINCT x.source) > 1 AS plusieurs_sources,"
                + " string_agg(DISTINCT x.source::text || chr(31) || x.artiste_brut, chr(30))"
                + " AS noms_publies"
                + " FROM observations o JOIN evenements e ON e.id = o.evenement_id"
                + " JOIN observations x ON x.evenement_id = e.id"
                + " WHERE o.url IN (:urls)"
                + " GROUP BY o.url HAVING COUNT(DISTINCT o.evenement_id) = 1",
            Map.of("urls", urls));

    final Map<String, Map<String, Object>> ficheParUrl = new HashMap<>();
    for (final Map<String, Object> ligne : existants) {
      ficheParUrl.put((String) ligne.get("url"), ligne);
    }

    for (final ValeurConcert c : candidats) {
      final Map<String, Object> fiche = ficheParUrl.getOrDefault(c.url(), Map.of());
      if (nomCorrompu(fiche, c)) {
        corrigerArtisteParUrl(c);
      }
    }
  }

  // Deux formes d'un même nom (« damien gillard rude ») relèvent de
  // ReconciliateurArtistes : corrigées ici aussi, le nom oscillait.
  private static boolean nomCorrompu(final Map<String, Object> fiche, final ValeurConcert concert) {
    final String existant = (String) fiche.get("artiste_norm");
    return existant != null
        && !existant.equals(concert.artisteNorm())
        && !CorrespondanceArtiste.estDoublonArtiste(existant, concert.artisteNorm())
        && !(Boolean.TRUE.equals(fiche.get("plusieurs_sources"))
            && prolonge(existant, concert.artisteNorm()))
        && !publieParUneAutreSource(fiche, existant, concert.source());
  }

  // Un nom corrompu ne vient d'aucune billetterie : celui qu'une autre publie est
  // le sien, et le remplacer le ferait osciller à chaque cycle.
  private static boolean publieParUneAutreSource(
      final Map<String, Object> fiche, final String artisteNorm, final String source) {
    return fiche.get("noms_publies") instanceof String nomsPublies
        && Arrays.stream(nomsPublies.split(SEPARATEUR_NOMS))
            .map(nom -> nom.split(SEPARATEUR_SOURCE, 2))
            .anyMatch(nom ->
                !nom[0].equals(source)
                    && Normalisation.normaliserTexte(nom[1]).equals(artisteNorm));
  }

  // Par mots entiers : une billetterie ajoute au nom le titre du spectacle.
  private static boolean prolonge(final String un, final String autre) {
    return un.startsWith(autre + " ") || autre.startsWith(un + " ");
  }

  // Filtre par url, seulement si elle ne désigne qu'une fiche : un pass en rassemble
  // plusieurs.
  private void corrigerArtisteParUrl(final ValeurConcert concert) {
    final MapSqlParameterSource params =
        new MapSqlParameterSource()
            .addValue("nouvelArtiste", concert.artiste())
            .addValue("nouvelArtisteNorm", concert.artisteNorm())
            .addValue("url", concert.url());
    // L'identité (evenements) et l'affichage (observations.artiste_brut) sont sur deux
    // tables : les deux sont corrigés, la seconde pour cette url seulement.
    final int nbCorrigees = renommerOuFusionner(params);
    jdbc.update(
        "UPDATE observations SET artiste_brut = :nouvelArtiste, updated_at = now()"
            + " WHERE url = :url",
        params);
    if (nbCorrigees > 0) {
      LOG.info(
          "artiste corrigé par url url={} nouveau={} count={}",
          concert.url(),
          concert.artisteNorm(),
          nbCorrigees);
    }
  }

  // Une fiche du même créneau porte déjà le nom corrigé : renommer rompt
  // l'unicité, les deux fiches n'en font qu'une.
  private int renommerOuFusionner(final MapSqlParameterSource params) {
    final List<Map<String, Object>> collisions =
        jdbc.queryForList(
            """
            SELECT x.id AS existante, e.id AS courante
            FROM evenements e
            JOIN evenements x ON x.id <> e.id AND x.artiste_norm = :nouvelArtisteNorm
             AND x.date = e.date AND x.heure IS NOT DISTINCT FROM e.heure
             AND x.salle_id IS NOT DISTINCT FROM e.salle_id
            WHERE e.id = (SELECT evenement_id FROM observations WHERE url = :url LIMIT 1)
            LIMIT 1
            """,
            params);
    if (!collisions.isEmpty()) {
      fusion.fusionnerDansFicheVivante(
          (UUID) collisions.get(0).get("existante"),
          (UUID) collisions.get(0).get("courante"),
          "même séance sous l'artiste principal");
      return 1;
    }
    return jdbc.update(
        "UPDATE evenements SET artiste_norm = :nouvelArtisteNorm, updated_at = now()"
            + " WHERE id = (SELECT evenement_id FROM observations WHERE url = :url LIMIT 1)"
            + " AND artiste_norm != :nouvelArtisteNorm",
        params);
  }
}
