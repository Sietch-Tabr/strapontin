/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.persister;

import fr.strapontin.core.CorrespondanceArtiste;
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
   * Corrige un artiste corrompu en s'ancrant sur l'URL de
   * l'événement (détail : CLAUDE.md, Fiches package/VIP). Un nom existant
   * qui n'est qu'une variante du nom entrant n'est pas corrompu : il est
   * laissé à {@link ReconciliateurArtistes}.
   * @param lot concerts après résolution des identités sources
   */
  /* package-private : appelé par ReconciliateurArtistes (même package). */
  void corrigerParUrl(final List<ValeurConcert> lot) {
    final List<ValeurConcert> candidats =
        lot.stream()
            .filter(
                c ->
                    c.url() != null
                        && !EligibiliteResolutionDeezer.estEligible(c.classification(), c.source()))
            .toList();
    if (candidats.isEmpty()) {
      return;
    }

    final List<String> urls = candidats.stream().map(ValeurConcert::url).distinct().toList();
    final List<Map<String, Object>> existants =
        jdbc.queryForList(
            "SELECT DISTINCT o.url AS url, e.artiste_norm AS artiste_norm"
                + " FROM observations o JOIN evenements e ON e.id = o.evenement_id"
                + " WHERE o.url IN (:urls)",
            Map.of("urls", urls));

    final Map<String, String> artisteNormParUrl = new HashMap<>();
    for (final Map<String, Object> ligne : existants) {
      artisteNormParUrl.put((String) ligne.get("url"), (String) ligne.get("artiste_norm"));
    }

    for (final ValeurConcert c : candidats) {
      final String artisteNormExistant = artisteNormParUrl.get(c.url());
      // Deux formes d'un même nom (« damien gillard rude ») relèvent de
      // ReconciliateurArtistes : corrigées ici aussi, le nom oscillait.
      if (artisteNormExistant == null
          || artisteNormExistant.equals(c.artisteNorm())
          || CorrespondanceArtiste.estDoublonArtiste(artisteNormExistant, c.artisteNorm())) {
        continue;
      }
      corrigerArtisteParUrl(c);
    }
  }

  // Filtre par url plutôt que par (artiste_norm, date, salle_norm) comme
  // ReconciliateurArtistes.corrigerArtisteExistantEnBase — deux fiches
  // partageant la même url désignent nécessairement le même événement réel,
  // quels que soient l'ancien nom corrompu et sa date/salle éventuellement
  // elles-mêmes faussées par le même mauvais rapprochement.
  private void corrigerArtisteParUrl(final ValeurConcert concert) {
    final MapSqlParameterSource params =
        new MapSqlParameterSource()
            .addValue("nouvelArtiste", concert.artiste())
            .addValue("nouvelArtisteNorm", concert.artisteNorm())
            .addValue("url", concert.url());
    // Identité (evenements.artiste_norm) et affichage de l'observation
    // concernée (observations.artiste_brut) vivent désormais sur deux tables
    // distinctes (#1192) — les deux doivent être corrigés, la seconde ne
    // portant que sur l'observation partageant cette url.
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

  // Une fiche du même créneau porte déjà le nom corrigé (la séance publiée sous
  // son second artiste, avant la règle du principal) : renommer rompt l'unicité,
  // les deux fiches n'en font qu'une.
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
