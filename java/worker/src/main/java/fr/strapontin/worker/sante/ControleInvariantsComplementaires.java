/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.sante;

import fr.strapontin.core.EchecPush;
import fr.strapontin.core.TitresDeSpectacle;
import fr.strapontin.worker.fetch.WorkerFetchCommun;
import fr.strapontin.worker.persister.FusionSeancesDeuxSourcesService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Invariants de données complémentaires : secrets TOTP, envois push,
 * annulations, hommages, séances déclarées dans deux salles et salles aux
 * fiches en absence. Une fiche annulée n'est plus une anomalie de séance.
 * @since 3.1.1
 * @author Kwaite
 */
final class ControleInvariantsComplementaires {

  private static final String TYPE_ENTITE_GLOBAL = "invariant";
  private static final String EVENEMENT = "evenement";
  private static final String DATE = "date";
  private static final String COLONNE_ARTISTE_NORM = "artiste_norm";
  private static final String CLE_HEURE = "heure";
  private static final String JUMEAU = "jumeau";
  private static final String SALLE = "salle";
  private static final String CLE_ARTISTE_NORM = "artisteNorm";
  private static final int MIN_FICHES_EN_ABSENCE = 3;
  // Cinq artistes communs sur deux jours voisins : une distribution de
  // festival, pas deux soirées d'un spectacle.
  private static final int ARTISTES_COMMUNS_MIN = 5;
  private static final int JOURS_MAX_ENTRE_SOIREES = 3;
  // Au-delà, les sessions sans compte ne viennent plus de visites isolées.
  /* package-private : lu par les tests (même package). */
  static final int SEUIL_SESSIONS_ANONYMES = 500;
  // Environ deux jours de cycles sans que la source renvoie la fiche suivie.
  private static final int SEUIL_FICHE_SUIVIE_EN_ABSENCE = 20;
  // Au-delà : théâtre à plusieurs salles internes, créneaux doubles légitimes.
  private static final int SEUIL_CRENEAUX_SALLE_MULTIPLE =
      FusionSeancesDeuxSourcesService.SEUIL_CRENEAUX_SALLE_MULTIPLE;

  // Deux salles d'une même ville plus éloignées ne jouent pas la même production.
  private static final int DISTANCE_MAX_SALLES_METRES = 2000;

  private static final String SQL_SEANCES_DANS_DEUX_SALLES =
      """
      SELECT CASE WHEN e1.first_seen >= e2.first_seen THEN e1.id ELSE e2.id END AS recent,
             CASE WHEN e1.first_seen >= e2.first_seen THEN e2.id ELSE e1.id END AS jumeau,
             e1.artiste_norm, e1.date::text AS date,
             coalesce(sa.nom, '?') AS salle_a, coalesce(sb.nom, '?') AS salle_b,
             e1.heure::text AS heure_a, e2.heure::text AS heure_b, (sa.id = sb.id) AS meme_salle
      FROM evenements e1
      JOIN evenements e2 ON e2.id > e1.id AND e2.date = e1.date
       AND e2.heure IS NOT NULL AND e1.heure IS NOT NULL
       AND abs(extract(epoch FROM (e2.heure - e1.heure))) <= 10800
       AND (e2.artiste_norm = e1.artiste_norm
            OR (e1.artiste_id IS NOT NULL AND e2.artiste_id = e1.artiste_id))
      JOIN salles sa ON sa.id = e1.salle_id
      JOIN salles sb ON sb.id = e2.salle_id
      WHERE e1.date >= CURRENT_DATE
        AND e1.statut IS DISTINCT FROM 'cancelled' AND e2.statut IS DISTINCT FROM 'cancelled'
        AND (sa.id = sb.id OR sa.salle_parent_id = sb.id OR sb.salle_parent_id = sa.id
             OR (lower(sa.ville) = lower(sb.ville)
                 AND (sa.latitude IS NULL OR sa.longitude IS NULL
                      OR sb.latitude IS NULL OR sb.longitude IS NULL
                      OR 2 * 6371000 * asin(sqrt(
                           power(sin(radians(sb.latitude - sa.latitude) / 2), 2)
                           + cos(radians(sa.latitude)) * cos(radians(sb.latitude))
                             * power(sin(radians(sb.longitude - sa.longitude) / 2), 2)))
                         <= :distanceMax)))
        AND NOT (sa.id = sb.id AND e1.heure = e2.heure)
        AND (sa.id <> sb.id OR NOT EXISTS (
          SELECT 1 FROM observations o1 JOIN observations o2 ON o2.source = o1.source
          WHERE o1.evenement_id = e1.id AND o2.evenement_id = e2.id))
        AND NOT (sa.id <> sb.id AND EXISTS (
          SELECT 1 FROM observations o1
          JOIN observations o2 ON o2.source = o1.source AND o2.url <> o1.url
          WHERE o1.evenement_id = e1.id AND o2.evenement_id = e2.id
            AND o1.source = 'eventim'))
        AND NOT EXISTS (
          SELECT 1 FROM salles_paires_distinctes d
          WHERE d.salle_a = LEAST(sa.id, sb.id) AND d.salle_b = GREATEST(sa.id, sb.id))
        AND EXISTS (SELECT 1 FROM observations o
                    WHERE o.evenement_id IN (e1.id, e2.id)
                      AND o.updated_at > now() - interval '7 days')
      """;

  private final NamedParameterJdbcTemplate jdbc;
  private final PublicationAnomalies publication;

  private final ControleDatesOrigineReport datesOrigineReport;
  private final ControleSeancesSiteEtBilletterie seancesSiteEtBilletterie;

  /* package-private : instancié par ControleInvariantsDonnees. */
  ControleInvariantsComplementaires(
      final NamedParameterJdbcTemplate jdbc, final SignalementMatchingService signalements) {
    this.jdbc = jdbc;
    this.publication = new PublicationAnomalies(signalements);
    this.datesOrigineReport = new ControleDatesOrigineReport(jdbc, publication);
    this.seancesSiteEtBilletterie = new ControleSeancesSiteEtBilletterie(jdbc, publication);
  }

  /**
   * @return nombre d'anomalies constatées, tous ces invariants confondus
   */
  /* package-private : appelé par ControleInvariantsDonnees. */
  int verifier() {
    return datesOrigineReport.verifier()
        + publication.publier("hommage_rattache_artiste", EVENEMENT, hommagesRattachesAUnArtiste())
        + publication.publier("annulation_une_billetterie", EVENEMENT, annulationsUneBilletterie())
        + publication.publier("secret_totp_non_chiffre", "utilisateur", secretsTotpNonChiffres())
        + publication.publier("envois_push_en_panne", TYPE_ENTITE_GLOBAL, envoisPushEnPanne())
        + publication.publier("seance_dans_deux_salles", EVENEMENT, seancesDansDeuxSalles())
        + publication.publier("creneau_double_meme_source", EVENEMENT, creneauxDoublesMemeSource())
        + seancesSiteEtBilletterie.verifier()
        + publication.publier("salle_fiches_en_absence", SALLE, sallesAvecFichesEnAbsence())
        + publication.publier("fiche_suivie_en_absence", EVENEMENT, fichesSuiviesEnAbsence())
        + publication.publier("plateau_identique_jours_voisins", EVENEMENT, plateauxIdentiques())
        + publication.publier("salle_sans_position", SALLE, sallesSansPosition())
        + publication.publier(
            "sessions_anonymes_nombreuses", TYPE_ENTITE_GLOBAL, sessionsAnonymesNombreuses());
  }

  // Un accès non authentifié ne crée pas de session : leur nombre ne croît
  // que si ce garde-fou saute.
  private Map<UUID, Map<String, Object>> sessionsAnonymesNombreuses() {
    final Integer nombre =
        jdbc.queryForObject(
            "SELECT count(*) FROM spring_session WHERE principal_name IS NULL"
                + " AND expiry_time > (extract(epoch FROM now()) * 1000)",
            Map.of(),
            Integer.class);
    return nombre != null && nombre > SEUIL_SESSIONS_ANONYMES
        ? PublicationAnomalies.globale(
            "sessions_anonymes_nombreuses", Map.of("nombre", String.valueOf(nombre)))
        : Map.of();
  }

  // Salle à concerts à venir que le géocodage n'a pas située : aucun
  // rapprochement ni contrôle géographique ne l'atteint.
  private Map<UUID, Map<String, Object>> sallesSansPosition() {
    final Map<UUID, Map<String, Object>> anomalies = new LinkedHashMap<>();
    jdbc.query(
        """
        SELECT s.id, s.nom, s.ville, s.dept, count(*) AS nb
        FROM salles s JOIN evenements e ON e.salle_id = s.id AND e.date >= CURRENT_DATE
        WHERE (s.latitude IS NULL OR s.longitude IS NULL) AND s.position_cherchee_le IS NOT NULL
        GROUP BY s.id, s.nom, s.ville, s.dept
        """,
        Map.of(),
        rs -> {
          final Map<String, Object> details = new LinkedHashMap<>();
          details.put(SALLE, rs.getString("nom"));
          details.put("ville", rs.getString("ville"));
          details.put("departement", rs.getString("dept"));
          details.put("concerts", rs.getLong("nb"));
          anomalies.put(rs.getObject("id", UUID.class), details);
        });
    return anomalies;
  }

  // Un billet « un jour » à la distribution complète d'un festival donne une
  // fiche par jour, une seule date est réelle : la plus récente est signalée.
  private Map<UUID, Map<String, Object>> plateauxIdentiques() {
    final Map<UUID, Map<String, Object>> anomalies = new LinkedHashMap<>();
    jdbc.query(
        """
        SELECT CASE WHEN e1.first_seen >= e2.first_seen THEN e1.id ELSE e2.id END AS recent,
               CASE WHEN e1.first_seen >= e2.first_seen THEN e2.id ELSE e1.id END AS jumeau,
               e1.artiste_norm, CAST(e1.date AS text) AS date_a, CAST(e2.date AS text) AS date_b,
               coalesce(s.nom, '?') AS salle,
               (SELECT count(*) FROM evenement_artistes a1
                 JOIN evenement_artistes a2 ON a2.artiste_norm = a1.artiste_norm
                WHERE a1.evenement_id = e1.id AND a2.evenement_id = e2.id) AS communs
        FROM evenements e1
        JOIN evenements e2 ON e2.id > e1.id AND e2.salle_id = e1.salle_id
         AND e2.artiste_norm = e1.artiste_norm AND e2.date <> e1.date
         AND abs(e2.date - e1.date) <= :joursMax
        LEFT JOIN salles s ON s.id = e1.salle_id
        WHERE e1.date >= CURRENT_DATE AND NOT e1.date_a_confirmer AND NOT e2.date_a_confirmer
          AND e1.statut IS DISTINCT FROM 'cancelled' AND e2.statut IS DISTINCT FROM 'cancelled'
          AND EXISTS (SELECT 1 FROM observations o WHERE o.evenement_id = e1.id
                        AND o.source = 'eventim')
          AND EXISTS (SELECT 1 FROM observations o WHERE o.evenement_id = e2.id
                        AND o.source = 'eventim')
          AND (SELECT count(*) FROM evenement_artistes a1
                JOIN evenement_artistes a2 ON a2.artiste_norm = a1.artiste_norm
               WHERE a1.evenement_id = e1.id AND a2.evenement_id = e2.id) >= :plateauMin
        """,
        Map.of("joursMax", JOURS_MAX_ENTRE_SOIREES, "plateauMin", ARTISTES_COMMUNS_MIN),
        rs -> {
          final Map<String, Object> details = new LinkedHashMap<>();
          details.put(CLE_ARTISTE_NORM, rs.getString(COLONNE_ARTISTE_NORM));
          details.put(SALLE, rs.getString(SALLE));
          details.put("dateA", rs.getString("date_a"));
          details.put("dateB", rs.getString("date_b"));
          details.put("artistesCommuns", rs.getLong("communs"));
          details.put(JUMEAU, rs.getObject(JUMEAU, UUID.class).toString());
          anomalies.put(rs.getObject("recent", UUID.class), details);
        });
    return anomalies;
  }

  /**
   * Fiche à venir suivie que ses sources ne renvoient plus depuis environ
   * deux jours : son heure et sa salle, figées à la dernière lecture, ne sont
   * plus garanties (une salle n'est signalée qu'à partir de plusieurs fiches).
   */
  private Map<UUID, Map<String, Object>> fichesSuiviesEnAbsence() {
    final Map<UUID, Map<String, Object>> anomalies = new LinkedHashMap<>();
    jdbc.query(
        """
        SELECT e.id, e.artiste_norm, e.date::text AS date, e.heure::text AS heure,
               coalesce(s.nom, '?') AS salle, e.absences_consecutives,
               (SELECT count(*) FROM user_matches um WHERE um.concert_id = e.id) AS suivis,
               (SELECT string_agg(DISTINCT o.source::text, ', ') FROM observations o
                 WHERE o.evenement_id = e.id) AS sources
        FROM evenements e LEFT JOIN salles s ON s.id = e.salle_id
        WHERE e.date >= CURRENT_DATE AND e.suppression_suggeree_le IS NULL
          AND e.maintenu_le IS NULL AND e.absences_consecutives >= :seuil
          AND e.statut IS DISTINCT FROM 'cancelled'
          AND EXISTS (SELECT 1 FROM user_matches um WHERE um.concert_id = e.id)
        """,
        Map.of("seuil", SEUIL_FICHE_SUIVIE_EN_ABSENCE),
        rs -> {
          final Map<String, Object> details = new LinkedHashMap<>();
          details.put(CLE_ARTISTE_NORM, rs.getString(COLONNE_ARTISTE_NORM));
          details.put(DATE, rs.getString(DATE));
          details.put(CLE_HEURE, rs.getString(CLE_HEURE));
          details.put(SALLE, rs.getString(SALLE));
          details.put("sources", rs.getString("sources"));
          details.put("absences", rs.getInt("absences_consecutives"));
          details.put("suivis", rs.getLong("suivis"));
          anomalies.put(rs.getObject("id", UUID.class), details);
        });
    return anomalies;
  }

  // Plusieurs fiches d'une salle au seuil « à vérifier » : signalées avant les
  // 50 absences qui les proposeraient à la suppression.
  private Map<UUID, Map<String, Object>> sallesAvecFichesEnAbsence() {
    final Map<UUID, Map<String, Object>> anomalies = new LinkedHashMap<>();
    jdbc.query(
        """
        SELECT s.id, s.nom, count(*) AS nb, max(e.absences_consecutives) AS absences_max,
               min(e.date)::text AS premiere
        FROM evenements e JOIN salles s ON s.id = e.salle_id
        WHERE e.date >= CURRENT_DATE AND e.suppression_suggeree_le IS NULL
          AND e.maintenu_le IS NULL AND e.absences_consecutives >= :seuil
          AND e.statut IS DISTINCT FROM 'cancelled'
        GROUP BY s.id, s.nom
        HAVING count(*) >= :minimum
        """,
        Map.of(
            "seuil",
            WorkerFetchCommun.SEUIL_ABSENCES_CONSECUTIVES,
            "minimum",
            MIN_FICHES_EN_ABSENCE),
        rs -> {
          final Map<String, Object> details = new LinkedHashMap<>();
          details.put(SALLE, rs.getString("nom"));
          details.put("fiches", rs.getLong("nb"));
          details.put("absencesMax", rs.getInt("absences_max"));
          details.put("premiere", rs.getString("premiere"));
          anomalies.put(rs.getObject("id", UUID.class), details);
        });
    return anomalies;
  }

  // L'adresse annonce un hommage, la fiche reste rattachée à l'artiste imité.
  private Map<UUID, Map<String, Object>> hommagesRattachesAUnArtiste() {
    final Map<UUID, Map<String, Object>> anomalies = new LinkedHashMap<>();
    jdbc.query(
        """
        SELECT e.id, e.artiste_norm, e.date FROM evenements e
        WHERE e.date >= CURRENT_DATE AND e.artiste_id IS NOT NULL
          AND EXISTS (SELECT 1 FROM observations o
                      WHERE o.evenement_id = e.id AND o.url ~* '(tribute|hommage)')
          AND e.decision_admin IS NULL
        """,
        Map.of(),
        rs -> {
          anomalies.put(
              UUID.fromString(rs.getString("id")),
              Map.of("artisteNorm", rs.getString(COLONNE_ARTISTE_NORM), DATE, rs.getString(DATE)));
        });
    return anomalies;
  }

  /**
   * Une séance à venir annulée par une source alors qu'une autre la présente
   * encore,
   * observations de moins de huit jours des deux côtés.
   */
  private Map<UUID, Map<String, Object>> annulationsUneBilletterie() {
    final Map<UUID, Map<String, Object>> anomalies = new LinkedHashMap<>();
    jdbc.query(
        """
        SELECT e.id, e.artiste_norm, e.date,
               (SELECT string_agg(DISTINCT o.source::text, ', ') FROM observations o
                 WHERE o.evenement_id = e.id AND o.statut = 'cancelled'
                   AND o.updated_at > now() - interval '8 days') AS annulee_par,
               (SELECT string_agg(DISTINCT o.source::text, ', ') FROM observations o
                 WHERE o.evenement_id = e.id AND o.statut IS DISTINCT FROM 'cancelled'
                   AND o.updated_at > now() - interval '8 days') AS encore_vue_par
        FROM evenements e
        WHERE e.date >= CURRENT_DATE AND e.decision_admin IS NULL
        """,
        Map.of(),
        rs -> {
          if (rs.getString("annulee_par") != null && rs.getString("encore_vue_par") != null) {
            anomalies.put(
                UUID.fromString(rs.getString("id")),
                Map.of(
                    "artisteNorm",
                    rs.getString(COLONNE_ARTISTE_NORM),
                    DATE,
                    rs.getString(DATE),
                    "annuleePar",
                    rs.getString("annulee_par"),
                    "encoreVuePar",
                    rs.getString("encore_vue_par")));
          }
        });
    return anomalies;
  }

  /**
   * Tous les envois vers un même service push échouent depuis des jours pour au
   * moins deux
   * comptes : la cause est côté application ou service, et aucun appareil n'est
   * retiré.
   */
  private Map<UUID, Map<String, Object>> envoisPushEnPanne() {
    final Map<String, Object> services = new LinkedHashMap<>();
    jdbc.query(
        """
        WITH abonnements AS (
          SELECT substring(endpoint from '^https?://[^/]+') AS service, user_id,
                 echecs_consecutifs > 0 AS en_echec, premier_echec_le, dernier_envoi_reussi_le
          FROM push_abonnements)
        SELECT service, count(DISTINCT user_id) FILTER (WHERE en_echec) AS comptes
        FROM abonnements
        GROUP BY service
        HAVING count(DISTINCT user_id) FILTER (WHERE en_echec) >= 2
           AND min(premier_echec_le) FILTER (WHERE en_echec)
               < now() - :jours * interval '1 day'
           AND (max(dernier_envoi_reussi_le) IS NULL
                OR max(dernier_envoi_reussi_le)
                   < min(premier_echec_le) FILTER (WHERE en_echec))
        """,
        Map.of("jours", EchecPush.JOURS_MIN_SERIE_ECHECS),
        rs -> {
          services.put(rs.getString("service"), rs.getInt("comptes") + " comptes");
        });
    return PublicationAnomalies.globale("envois_push_en_panne", services);
  }

  /**
   * Un secret chiffré est un base64 d'au moins 28 octets ; un Base32 brut ou
   * toute autre
   * forme est un secret resté en clair (ou corrompu). Le motif évite de
   * déchiffrer.
   */
  private Map<UUID, Map<String, Object>> secretsTotpNonChiffres() {
    final Map<UUID, Map<String, Object>> anomalies = new LinkedHashMap<>();
    jdbc.query(
        """
        SELECT id FROM users
        WHERE two_factor_secret IS NOT NULL
          AND (two_factor_secret ~ '^[A-Z2-7]+=*$'
               OR two_factor_secret !~ '^[A-Za-z0-9+/]{40,}={0,2}$')
        """,
        Map.of(),
        rs -> {
          anomalies.put(
              PublicationAnomalies.uuidDe(rs.getString("id")),
              Map.of("utilisateurId", rs.getString("id")));
        });
    return anomalies;
  }

  /**
   * Même concert sur deux salles déclarées distinctes (admin ou répartition) :
   * un lieu resté sur la mauvaise salle l'a recréé, le plus récent est signalé.
   * Même artiste et même date, heures à moins de trois heures : salle et
   * sous-salle, salles d'une même commune, ou même salle sans billetterie
   * commune. Les paires déclarées distinctes relèvent de
   * concert_double_salles_distinctes.
   */
  private Map<UUID, Map<String, Object>> seancesDansDeuxSalles() {
    final Map<UUID, Map<String, Object>> anomalies = new LinkedHashMap<>();
    jdbc.query(
        SQL_SEANCES_DANS_DEUX_SALLES,
        Map.of("distanceMax", DISTANCE_MAX_SALLES_METRES),
        rs -> {
          final boolean memeSalle = rs.getBoolean("meme_salle");
          anomalies.put(
              rs.getObject("recent", UUID.class),
              Map.of(
                  "artiste",
                  rs.getString(COLONNE_ARTISTE_NORM),
                  DATE,
                  rs.getString(DATE),
                  memeSalle ? "salle" : "salles",
                  memeSalle
                      ? rs.getString("salle_a")
                      : rs.getString("salle_a") + " / " + rs.getString("salle_b"),
                  "heures",
                  rs.getString("heure_a") + " / " + rs.getString("heure_b"),
                  JUMEAU,
                  rs.getObject(JUMEAU, UUID.class).toString()));
        });
    return anomalies;
  }

  /**
   * Deux fiches de la même billetterie au même créneau et dans la même salle,
   * sans artiste reconnu : un seul lieu ne reçoit pas deux concerts à la fois,
   * mais la billetterie peut vendre un même concert sous plusieurs programmes.
   * Détecté seulement, jamais fusionné. Une salle qui en cumule plusieurs a
   * plusieurs salles internes : ses créneaux doubles ne sont pas signalés.
   */
  private Map<UUID, Map<String, Object>> creneauxDoublesMemeSource() {
    final List<Map<String, Object>> paires =
        jdbc.queryForList(
            """
            WITH ev AS (
              SELECT e.id, e.salle_id, e.date, e.heure, e.artiste_norm, e.first_seen,
                     bool_and(o.source = 'eventim') AS eventim_seul
              FROM evenements e JOIN observations o ON o.evenement_id = e.id
              WHERE e.date >= CURRENT_DATE AND e.salle_id IS NOT NULL AND e.heure IS NOT NULL
                AND e.artiste_id IS NULL AND e.statut IS DISTINCT FROM 'cancelled'
              GROUP BY e.id),
            paires AS (
              SELECT salle_id, date, heure,
                     (array_agg(id ORDER BY first_seen DESC, id))[1] AS recent,
                     (array_agg(id ORDER BY first_seen DESC, id))[2] AS jumeau,
                     (array_agg(artiste_norm ORDER BY id))[1] AS titre_a,
                     (array_agg(artiste_norm ORDER BY id))[2] AS titre_b
              FROM ev GROUP BY salle_id, date, heure
              HAVING count(*) = 2 AND bool_and(eventim_seul))
            SELECT p.recent, p.jumeau, p.salle_id, p.titre_a, p.titre_b, s.nom AS salle,
                   CAST(p.date AS text) AS date, CAST(p.heure AS text) AS heure,
                   s.plusieurs_scenes AS plusieurs_scenes
            FROM paires p JOIN salles s ON s.id = p.salle_id
            """,
            Map.of());
    final Map<Object, Long> parSalle =
        paires.stream()
            .collect(Collectors.groupingBy(paire -> paire.get("salle_id"), Collectors.counting()));
    final Map<UUID, Map<String, Object>> anomalies = new LinkedHashMap<>();
    for (final Map<String, Object> paire : paires) {
      // Un théâtre à plusieurs salles joue des spectacles différents au même
      // créneau ; deux variantes d'un même programme dans une église, non.
      if ((parSalle.get(paire.get("salle_id")) >= SEUIL_CRENEAUX_SALLE_MULTIPLE
              || Boolean.TRUE.equals(paire.get("plusieurs_scenes")))
          && !TitresDeSpectacle.sontVariantes(
              (String) paire.get("titre_a"), (String) paire.get("titre_b"))) {
        continue;
      }
      anomalies.put((UUID) paire.get("recent"), detailsCreneauDouble(paire));
    }
    return anomalies;
  }

  private static Map<String, Object> detailsCreneauDouble(final Map<String, Object> paire) {
    return Map.of(
        SALLE,
        paire.get(SALLE),
        DATE,
        paire.get(DATE),
        "heure",
        paire.get("heure"),
        "intitules",
        paire.get("titre_a") + " / " + paire.get("titre_b"),
        JUMEAU,
        paire.get(JUMEAU).toString());
  }
}
