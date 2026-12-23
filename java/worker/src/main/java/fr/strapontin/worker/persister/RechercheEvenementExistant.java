/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.persister;

import fr.strapontin.core.CorrespondanceArtiste;
import fr.strapontin.core.ProduitEventim;
import fr.strapontin.core.ReglesCommunes;
import java.sql.Time;
import java.sql.Types;
import java.time.Duration;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Événement canonique déjà en base pour un concert entrant : correspondance
 * exacte, sinon même salle et même date avec artiste doublon et heures
 * compatibles (fiches package Ticketmaster comprises).
 * @since 3.0.2
 * @author Kwaite
 */
final class RechercheEvenementExistant {

  /**
   * Écart d'heure toléré entre deux fiches TM d'un même événement, très en
   * dessous de tout écart matinée/soirée réel.
   * Écart d'heure toléré pour un même produit Eventim : au-delà, deux séances.
   */
  private static final int ECART_MAX_PRODUIT_MINUTES = 60;

  private static final String CLE_SALLE_ID = "salleId";
  private static final String CLE_DATE = "date";
  private static final String CLE_HEURE = "heure";

  private final NamedParameterJdbcTemplate jdbc;
  private final RechercheProduitDeplace produitDeplace;

  /* package-private : instancié par PersisteurConcertsDb. */
  RechercheEvenementExistant(final NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
    this.produitDeplace = new RechercheProduitDeplace(jdbc);
  }

  /* package-private : appelé par PersisteurConcertsDb. */
  UUID exact(final ValeurConcert concert) {
    final MapSqlParameterSource paramsExact =
        new MapSqlParameterSource()
            .addValue("artisteNorm", concert.artisteNorm())
            .addValue(CLE_DATE, concert.date(), Types.DATE)
            .addValue(CLE_HEURE, concert.heure(), Types.TIME)
            .addValue(
                CLE_SALLE_ID,
                concert.salleId() != null ? concert.salleId().toString() : null,
                Types.VARCHAR)
            .addValue("ville", concert.brut().ville(), Types.VARCHAR);
    final List<UUID> exact =
        jdbc.query(
            "SELECT id FROM evenements WHERE artiste_norm = :artisteNorm AND date = :date"
                + " AND heure IS NOT DISTINCT FROM :heure"
                + " AND salle_id IS NOT DISTINCT FROM CAST(:salleId AS uuid)"
                // Sans salle, la ville distingue ; absente ou réécrite, c'est la même fiche.
                + " AND (salle_id IS NOT NULL"
                + "   OR NULLIF(ville, '') IS NULL OR NULLIF(:ville, '') IS NULL"
                + "   OR regexp_replace(unaccent(lower(ville)), '[^a-z0-9]+', ' ', 'g')"
                + "    = regexp_replace(unaccent(lower(:ville)), '[^a-z0-9]+', ' ', 'g'))"
                + " ORDER BY (lower(ville) IS NOT DISTINCT FROM lower(:ville)) DESC, id",
            paramsExact,
            (rs, _) -> rs.getObject("id", UUID.class));
    return exact.isEmpty() ? null : exact.get(0);
  }

  /**
   * Événement qui porte déjà ce produit le même jour dans la même salle, quels
   * que soient le titre et l'heure publiés : produit Eventim (son identifiant
   * survit au titre, pas l'adresse), page d'un site de salle ou adresse
   * Ticketmaster. Plusieurs candidats : le mieux entretenu, la fusion nocturne
   * rapproche les autres (pour Ticketmaster, aucun : choix ambigu).
   * @return l'événement, ou {@code null} sans candidat ou si les artistes divergent
   */
  /* package-private : appelé par PersisteurConcertsDb. */
  UUID parProduit(final ValeurConcert concert, final List<ValeurConcert> lot) {
    final UUID memeJour = parProduitMemeJour(concert);
    if (memeJour != null || !ProduitsDuLot.estUnique(lot, concert)) {
      return memeJour;
    }
    return produitDeplace.chercher(concert);
  }

  private UUID parProduitMemeJour(final ValeurConcert concert) {
    final String condition = CritereProduitEvenement.condition(concert);
    if (condition == null) {
      return null;
    }
    final List<Map<String, Object>> candidats =
        jdbc.queryForList(
            "SELECT e.id AS id, e.artiste_id AS artiste_id, e.heure AS heure"
                + " FROM observations o JOIN evenements e ON e.id = o.evenement_id"
                + " WHERE "
                + condition
                + " AND e.date = :date"
                + " AND (e.salle_id IS NULL OR CAST(:salleId AS uuid) IS NULL"
                + "      OR e.salle_id = CAST(:salleId AS uuid))"
                + " ORDER BY e.absences_consecutives, e.first_seen, e.id",
            new MapSqlParameterSource()
                .addValue("produit", ProduitEventim.identifiant(concert.url()).orElse(null))
                .addValue("url", concert.url())
                .addValue("source", concert.source())
                .addValue(CLE_DATE, concert.date(), Types.DATE)
                .addValue(
                    CLE_SALLE_ID,
                    concert.salleId() != null ? concert.salleId().toString() : null,
                    Types.VARCHAR));
    if (CritereProduitEvenement.choixAmbigu(concert, candidats.size())) {
      return null;
    }
    for (final Map<String, Object> c : candidats) {
      final UUID candArtisteId = (UUID) c.get("artiste_id");
      final boolean artistesDivergents =
          concert.artisteId() != null
              && candArtisteId != null
              && !concert.artisteId().equals(candArtisteId);
      final Object heureBrute = c.get(CLE_HEURE);
      final LocalTime heure = heureBrute != null ? ((Time) heureBrute).toLocalTime() : null;
      if (!artistesDivergents && heureProche(heure, concert.heure())) {
        return (UUID) c.get("id");
      }
    }
    return null;
  }

  /**
   * Retire d'une fiche les anciennes adresses du produit Eventim qu'une
   * publication vient de renommer.
   * @param evenementId fiche retrouvée par son produit
   * @param concert publication entrante
   */
  /* package-private : appelé par PersisteurConcertsDb (même package). */
  void retirerAnciennesAdressesProduit(final UUID evenementId, final ValeurConcert concert) {
    if (!"eventim".equals(concert.source())) {
      return;
    }
    jdbc.update(
        "DELETE FROM observations o WHERE o.evenement_id = CAST(:id AS uuid)"
            + " AND o.source = 'eventim' AND o.url IS DISTINCT FROM :url AND "
            + ProduitEventim.expressionSql("o")
            + " = :produit",
        Map.of(
            "id",
            evenementId.toString(),
            "url",
            concert.url(),
            "produit",
            ProduitEventim.identifiant(concert.url()).orElse("")));
  }

  private static boolean heureProche(final LocalTime existante, final LocalTime entrante) {
    return existante == null
        || entrante == null
        || Math.abs(Duration.between(existante, entrante).toMinutes()) <= ECART_MAX_PRODUIT_MINUTES;
  }

  /**
   * return en dernière position de boucle nécessaire : arrête la recherche au
   * premier candidat compatible plutôt que de poursuivre l'itération sans effet
   * utile.
   */
  @SuppressWarnings("PMD.AvoidBranchingStatementAsLastInLoop")
  /* package-private : appelé par PersisteurConcertsDb. */
  UUID parSalleEtDate(final ValeurConcert concert) {
    final List<Map<String, Object>> candidats =
        jdbc.queryForList(
            """
            SELECT e.id AS id, e.artiste_id AS artiste_id, e.artiste_norm AS artiste_norm,
                   e.heure AS heure,
                   (SELECT bool_and(COALESCE(o.url ~* '/pack/', false)) FROM observations o
                     WHERE o.evenement_id = e.id) AS offres_package_seulement
            FROM evenements e WHERE e.salle_id = CAST(:salleId AS uuid) AND e.date = :date
            """,
            Map.of(CLE_SALLE_ID, concert.salleId().toString(), CLE_DATE, concert.date()));
    final boolean entrantPackage = estPackage(concert.url());
    for (final Map<String, Object> c : candidats) {
      final Object heureBrute = c.get(CLE_HEURE);
      final LocalTime heureExistante =
          heureBrute != null ? ((Time) heureBrute).toLocalTime() : null;
      if (!artisteCorrespond(concert, c, heureExistante)) {
        continue;
      }
      final boolean candidatPackage = Boolean.TRUE.equals(c.get("offres_package_seulement"));
      if (!heuresCompatibles(heureExistante, concert.heure(), candidatPackage, entrantPackage)) {
        continue;
      }
      return (UUID) c.get("id");
    }
    return null;
  }

  /**
   * Même artiste : même {@code artiste_id} s'il est résolu ; sinon nom
   * doublon, ou même affiche quand l'heure est la même (co-plateau, suffixe
   * « 1ère partie » ajouté par une seule billetterie).
   */
  private static boolean artisteCorrespond(
      final ValeurConcert concert, final Map<String, Object> candidat, final LocalTime heure) {
    final UUID candArtisteId = (UUID) candidat.get("artiste_id");
    if (concert.artisteId() != null) {
      return concert.artisteId().equals(candArtisteId);
    }
    if (candArtisteId != null) {
      return false;
    }
    final String candArtisteNorm = (String) candidat.get("artiste_norm");
    return CorrespondanceArtiste.estDoublonArtiste(candArtisteNorm, concert.artisteNorm())
        || memeHeure(heure, concert.heure())
            && CorrespondanceArtiste.estMemeAffiche(candArtisteNorm, concert.artisteNorm());
  }

  private static boolean memeHeure(final LocalTime existante, final LocalTime entrante) {
    return existante != null
        && entrante != null
        && Math.abs(Duration.between(existante, entrante).toMinutes())
            <= ReglesCommunes.TOLERANCE_HEURE_MINUTES;
  }

  /**
   * Motif d'URL Ticketmaster signant un événement "package"/VIP — jamais
   * accessible à un achat de billetterie standard, ne doit jamais empêcher le
   * rapprochement avec la fiche normale du même événement réel.
   */
  private static boolean estPackage(final String url) {
    return url != null && url.matches("(?i).*\\Q/pack/\\E.*");
  }

  private static boolean heuresCompatibles(
      final LocalTime existante,
      final LocalTime entrante,
      final boolean packageExistant,
      final boolean packageEntrant) {
    if (packageExistant || packageEntrant) {
      return true;
    }
    if (existante == null || entrante == null) {
      return true;
    }
    final long diffMinutes = Math.abs(Duration.between(existante, entrante).toMinutes());
    return diffMinutes <= ReglesCommunes.TOLERANCE_HEURE_MINUTES;
  }
}
