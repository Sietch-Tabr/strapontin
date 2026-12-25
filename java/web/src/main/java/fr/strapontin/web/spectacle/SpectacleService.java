/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.spectacle;

import static fr.strapontin.web.concert.FiltreConcertsBuilder.CONCERTS_PAR_PAGE;

import fr.strapontin.web.LecturesParalleles;
import fr.strapontin.web.Pagination;
import fr.strapontin.web.concert.FiltreConcerts;
import fr.strapontin.web.concert.FiltreConcertsBuilder;
import fr.strapontin.web.utilisateur.SuivisUtilisateur;
import fr.strapontin.web.utilisateur.UserConfigService;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Service de gestion des spectacles suivis par un utilisateur — requêtes SQL
 * dynamiques avec filtres multiples, pagination à 100/page. Les requêtes
 * indépendantes (COUNT, filtres, suivi) sont parallélisées via {@link
 * CompletableFuture} sur des threads virtuels.
 * @since 2.1.0
 * @author Kwaite
 */
@Service
public class SpectacleService {

  private static final Logger LOG = LoggerFactory.getLogger(SpectacleService.class);

  private static final String CLE_USER_ID = "userId";
  private static final String CLE_AUJOURDHUI = "aujourd8";

  private final NamedParameterJdbcTemplate jdbc;
  private final UserConfigService userConfigService;

  /**
   * @param jdbc accès JDBC
   * @param userConfigService lecture du filtre de disponibilité
   */
  public SpectacleService(
      final NamedParameterJdbcTemplate jdbc, final UserConfigService userConfigService) {
    this.jdbc = jdbc;
    this.userConfigService = userConfigService;
  }

  /**
   * Liste les spectacles selon les filtres fournis, paginés à 100 par page
   * (COUNT/filtres/nbSuivi calculés en parallèle de la requête principale).
   * @param userId identifiant de l'utilisateur
   * @param filtre critères de filtrage et de pagination
   * @return réponse paginée avec filtres disponibles
   */
  public ReponseSpectacles listerSpectacles(final String userId, final FiltreConcerts filtre) {
    Objects.requireNonNull(filtre, "filtre");
    Objects.requireNonNull(userId);
    final LocalDate aujourd8 = LocalDate.now();
    final int pageNum = Pagination.numeroBorne(filtre.page());
    final boolean filtreDisponibles = userConfigService.lireFiltreDisponibles(userId);
    final boolean inclureIndisponibles =
        filtre.indisponibles() != null ? "1".equals(filtre.indisponibles()) : !filtreDisponibles;
    final String conditionMasque = filtre.masques() ? "NOT NULL" : "NULL";

    final Map<String, Object> params = new HashMap<>();
    params.put(CLE_USER_ID, userId);
    params.put(CLE_AUJOURDHUI, aujourd8);
    final StringBuilder whereClause =
        construireWhere(userId, filtre, conditionMasque, inclureIndisponibles, aujourd8, params);

    final String selectSql = requetePage(whereClause, filtre.tri());

    final Map<String, Object> paramsPage = new HashMap<>(params);
    paramsPage.put("limit", CONCERTS_PAR_PAGE);
    paramsPage.put("offset", pageNum * CONCERTS_PAR_PAGE);

    final Map<String, Object> baseParams = Map.of(CLE_USER_ID, userId, CLE_AUJOURDHUI, aujourd8);

    // COUNT et nbSuivi démarrés en parallèle pendant l'exécution de la requête
    // principale
    final CompletableFuture<Integer> futureTotal =
        LecturesParalleles.lancer(() -> compterTotal(whereClause, params));
    final CompletableFuture<Integer> futureNbSuivi =
        LecturesParalleles.lancer(() -> compterSuivi(baseParams));
    final CompletableFuture<Integer> futureNbIndisponibles =
        LecturesParalleles.lancer(
            () -> compterIndisponibles(userId, filtre, conditionMasque, aujourd8, baseParams));

    // Requête principale sur le thread courant pendant que les futures
    // s'exécutent
    final List<SpectacleDto> concerts =
        jdbc.query(selectSql, paramsPage, (rs, _) -> mapSpectacle(rs));

    final FiltresDisponibles filtresDispos = chargerFiltresDisponibles(conditionMasque, baseParams);

    final int total = futureTotal.join();

    return new ReponseSpectacles(
        concerts,
        pageNum,
        Math.max(1, (int) Math.ceil((double) total / CONCERTS_PAR_PAGE)),
        total,
        filtresDispos.genres(),
        filtresDispos.mois(),
        filtresDispos.classifications(),
        inclureIndisponibles,
        futureNbIndisponibles.join(),
        futureNbSuivi.join() > 0);
  }

  /**
   * Construit la clause WHERE de la requête principale à partir des filtres
   * ({@code userId}/{@code filtre}/{@code conditionMasque}/{@code
   * inclureIndisponibles}/{@code aujourd8}) et remplit {@code params}.
   * @return la clause WHERE construite
   */
  private StringBuilder construireWhere(
      final String userId,
      final FiltreConcerts filtre,
      final String conditionMasque,
      final boolean inclureIndisponibles,
      final LocalDate aujourd8,
      final Map<String, Object> params) {

    final StringBuilder where =
        new StringBuilder(
            """
            um.user_id = :userId
            AND c.date >= :aujourd8
            AND um.masque_le IS %s
            """
                .formatted(conditionMasque));

    if (filtre.quinzaine()) {
      where.append(" AND c.date <= :dans15Jours");
      params.put("dans15Jours", aujourd8.plusDays(15));
    }
    if (!inclureIndisponibles) {
      where.append(" AND ").append(FiltreConcertsBuilder.CONDITION_DISPONIBLE);
    }

    final String recherche = FiltreConcertsBuilder.tronquer(filtre.recherche(), 100);
    if (!recherche.isEmpty()) {
      where.append(" AND unaccent(c.artiste) ILIKE unaccent(:recherche)");
      params.put("recherche", "%" + recherche + "%");
    }
    FiltreConcertsBuilder.appliquerMois(where, params, filtre.mois());
    FiltreConcertsBuilder.appliquerClassification(where, params, filtre.classification());
    FiltreConcertsBuilder.appliquerGenre(
        where, params, FiltreConcertsBuilder.tronquer(filtre.genre(), 50));
    appliquerFiltreSources(where, params, userId, filtre.sources());
    return where;
  }

  /**
   * Restreint les résultats aux concerts des artistes/salles suivis selon
   * les sources actives.
   * @param where clause WHERE en construction
   * @param params paramètres nommés
   * @param userId identifiant de l'utilisateur
   * @param sources sources actives ({@code "artistes"}, {@code "salles"})
   */
  private void appliquerFiltreSources(
      final StringBuilder where,
      final Map<String, Object> params,
      final String userId,
      final List<String> sources) {
    final boolean sourceArtistes =
        sources == null || sources.isEmpty() || sources.contains("artistes");
    final boolean sourceSalles = sources == null || sources.isEmpty() || sources.contains("salles");

    if (sourceArtistes && !sourceSalles) {
      appliquerFiltreEntite(
          where,
          params,
          "SELECT artiste_id FROM user_artistes WHERE user_id = :u",
          userId,
          "(c.artiste_id IN (:artisteIds) OR EXISTS (SELECT 1 FROM evenement_artistes ea"
              + " WHERE ea.evenement_id = c.id AND ea.artiste_id IN (:artisteIds)))",
          "artisteIds");
    } else if (sourceSalles && !sourceArtistes) {
      appliquerFiltreEntite(
          where,
          params,
          "SELECT salle_id FROM user_salles WHERE user_id = :u",
          userId,
          "(c.salle_id IN (:salleIds) OR c.salle_id IN"
              + " (SELECT id FROM salles WHERE salle_parent_id IN (:salleIds)))",
          "salleIds");
    }
  }

  private void appliquerFiltreEntite(
      final StringBuilder where,
      final Map<String, Object> params,
      final String sqlIds,
      final String userId,
      final String clauseIn,
      final String cleParam) {
    final List<UUID> ids = jdbc.queryForList(sqlIds, Map.of("u", userId), UUID.class);
    if (ids.isEmpty()) {
      where.append(" AND false");
    } else {
      where.append(" AND ").append(clauseIn);
      params.put(cleParam, ids);
    }
  }

  /**
   * Compte le nombre total de matches correspondant aux filtres (pour la
   * pagination).
   *
   * @param whereClause clause WHERE de la requête principale
   * @param params paramètres nommés
   * @return le nombre total de concerts
   */
  private static String requetePage(final StringBuilder whereClause, final String tri) {
    return """
    SELECT c.id, COALESCE(a.nom, c.artiste) AS artiste, c.date::text, c.heure::text,
           c.salle, c.ville, c.url, c.classification, c.first_seen, c.statut, um.vu_le,
           c.presale_debut, c.presale_nom, c.absence_detectee_le, c.date_a_confirmer
    FROM user_matches um
    INNER JOIN concerts c ON um.concert_id = c.id
    LEFT JOIN artistes a ON a.id = c.artiste_id
    WHERE %s
    ORDER BY %s
    LIMIT :limit OFFSET :offset
    """
        .formatted(whereClause, FiltreConcertsBuilder.clauseTri(tri));
  }

  // Mêmes filtres, restreints aux concerts indisponibles : nombre que le filtre
  // « Indisponibles » ajouterait.
  private int compterIndisponibles(
      final String userId,
      final FiltreConcerts filtre,
      final String conditionMasque,
      final LocalDate aujourd8,
      final Map<String, Object> baseParams) {
    final Map<String, Object> params = new HashMap<>(baseParams);
    final StringBuilder where =
        construireWhere(userId, filtre, conditionMasque, true, aujourd8, params)
            .append(" AND NOT ")
            .append(FiltreConcertsBuilder.CONDITION_DISPONIBLE);
    return compterTotal(where, params);
  }

  private int compterTotal(final StringBuilder whereClause, final Map<String, Object> params) {
    return Objects.requireNonNullElse(
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM user_matches um INNER JOIN concerts c"
                + " ON um.concert_id = c.id WHERE "
                + whereClause,
            new HashMap<>(params),
            Integer.class),
        0);
  }

  /**
   * Compte le nombre d'artistes et salles suivis par l'utilisateur.
   *
   * @param baseParams paramètres de base ({@code userId})
   * @return le nombre total de suivis
   */
  private int compterSuivi(final Map<String, Object> baseParams) {
    return SuivisUtilisateur.nombreTotal(jdbc, (String) baseParams.get("userId"));
  }

  /**
   * Charge les valeurs distinctes de genre, mois et classification
   * disponibles (CTE unique).
   * @param conditionMasque {@code "NULL"} ou {@code "NOT NULL"}
   * @param baseParams paramètres de base ({@code userId}, {@code aujourd8})
   * @return les filtres disponibles regroupés par type
   */
  private FiltresDisponibles chargerFiltresDisponibles(
      final String conditionMasque, final Map<String, Object> baseParams) {
    final String cteFiltresSql =
        """
        WITH filtres_base AS (
          SELECT c.genre, to_char(c.date, 'YYYY-MM') AS mois, c.classification
          FROM user_matches um
          INNER JOIN concerts c ON um.concert_id = c.id
          WHERE um.user_id = :userId
            AND c.date >= :aujourd8
            AND um.masque_le IS %s
        )
        SELECT 'genre'          AS type, genre          AS valeur
          FROM (SELECT DISTINCT genre FROM filtres_base WHERE genre IS NOT NULL) g
        UNION ALL
        SELECT 'mois'           AS type, mois           AS valeur
          FROM (SELECT DISTINCT mois  FROM filtres_base) m
        UNION ALL
        SELECT 'classification' AS type, classification AS valeur
          FROM (SELECT DISTINCT classification FROM filtres_base
                WHERE classification IS NOT NULL) cl
        ORDER BY type, valeur
        """
            .formatted(conditionMasque);

    final List<String> genres = new ArrayList<>();
    final List<String> mois = new ArrayList<>();
    final List<String> classifications = new ArrayList<>();
    jdbc.query(
        cteFiltresSql,
        baseParams,
        rs -> {
          switch (rs.getString("type")) {
            case "genre" -> genres.add(rs.getString("valeur"));
            case "mois" -> mois.add(rs.getString("valeur"));
            case "classification" -> classifications.add(rs.getString("valeur"));
            default -> LOG.warn("type de filtre inconnu ignoré : {}", rs.getString("type"));
          }
        });
    return new FiltresDisponibles(genres, mois, classifications);
  }

  /**
   * Mappe une ligne de résultat vers un {@link SpectacleDto}.
   *
   * @param rs ligne de résultat positionnée
   * @return le DTO correspondant
   * @throws SQLException en cas d'erreur de lecture
   */
  private SpectacleDto mapSpectacle(final ResultSet rs) throws SQLException {
    final Instant firstSeen =
        rs.getTimestamp("first_seen") != null ? rs.getTimestamp("first_seen").toInstant() : null;
    final Instant presaleDebut =
        rs.getTimestamp("presale_debut") != null
            ? rs.getTimestamp("presale_debut").toInstant()
            : null;
    return new SpectacleDto(
        rs.getString("id"),
        rs.getString("artiste"),
        rs.getString("date"),
        rs.getString("heure"),
        rs.getString("salle"),
        rs.getString("ville"),
        rs.getString("url"),
        rs.getString("classification"),
        firstSeen,
        rs.getString("statut"),
        rs.getTimestamp("vu_le") == null,
        presaleDebut,
        rs.getString("presale_nom"),
        rs.getTimestamp("absence_detectee_le") != null,
        rs.getBoolean("date_a_confirmer"));
  }

  /**
   * Masque ou démasque un concert pour l'utilisateur courant.
   *
   * @param userId identifiant de l'utilisateur
   * @param concertId identifiant UUID du concert
   * @param masquer {@code true} pour masquer, {@code false} pour démasquer
   */
  public void modifierMatch(final String userId, final String concertId, final boolean masquer) {
    Objects.requireNonNull(concertId, "concertId");
    Objects.requireNonNull(userId);
    final String sql =
        masquer
            ? "UPDATE user_matches SET masque_le = now() WHERE user_id = :userId AND concert_id"
                + " = CAST(:concertId AS uuid)"
            : "UPDATE user_matches SET masque_le = NULL WHERE user_id = :userId AND concert_id"
                + " = CAST(:concertId AS uuid)";
    jdbc.update(sql, Map.of(CLE_USER_ID, userId, "concertId", concertId));
  }

  /**
   * Masque tous les concerts d'un artiste — filtre sur {@code artiste_id}
   * (référentiel, stable) plutôt que {@code artiste_norm}, qui peut diverger
   * pour un même artiste réel selon la source/le lot de fetch.
   * @param userId identifiant de l'utilisateur
   * @param artisteId UUID stable de l'artiste dans le référentiel
   */
  public void masquerArtiste(final String userId, final UUID artisteId) {
    Objects.requireNonNull(artisteId);
    Objects.requireNonNull(userId);
    jdbc.update(
        """
        UPDATE user_matches SET masque_le = now()
        WHERE user_id = :userId
          AND masque_le IS NULL
          AND concert_id IN (
            SELECT id FROM concerts
            WHERE (artiste_id = CAST(:artisteId AS uuid)
                   OR id IN (SELECT evenement_id FROM evenement_artistes
                             WHERE artiste_id = CAST(:artisteId AS uuid)))
              AND date >= :aujourd8
          )
        """,
        Map.of(
            CLE_USER_ID,
            userId,
            "artisteId",
            artisteId.toString(),
            CLE_AUJOURDHUI,
            LocalDate.now()));
  }

  /**
   * Démasque tous les concerts d'un artiste — filtre sur {@code artiste_id}
   * plutôt que {@code artiste_norm}, voir {@link #masquerArtiste}.
   * @param userId identifiant de l'utilisateur
   * @param artisteId UUID stable de l'artiste dans le référentiel
   */
  public void demasquerArtiste(final String userId, final UUID artisteId) {
    Objects.requireNonNull(artisteId);
    Objects.requireNonNull(userId);
    jdbc.update(
        """
        UPDATE user_matches SET masque_le = NULL
        WHERE user_id = :userId
          AND concert_id IN (
            SELECT id FROM concerts
            WHERE (artiste_id = CAST(:artisteId AS uuid)
                   OR id IN (SELECT evenement_id FROM evenement_artistes
                             WHERE artiste_id = CAST(:artisteId AS uuid)))
              AND date >= :aujourd8
          )
        """,
        Map.of(
            CLE_USER_ID,
            userId,
            "artisteId",
            artisteId.toString(),
            CLE_AUJOURDHUI,
            LocalDate.now()));
  }

  /**
   * Valeurs distinctes disponibles pour les filtres de la page spectacles.
   *
   * @param genres genres présents dans les matches
   * @param mois mois (YYYY-MM) présents
   * @param classifications classifications présentes
   */
  private record FiltresDisponibles(
      List<String> genres, List<String> mois, List<String> classifications) {}
}
