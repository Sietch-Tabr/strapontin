/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.decouverte;

import static fr.strapontin.web.concert.FiltreConcertsBuilder.CONCERTS_PAR_PAGE;

import fr.strapontin.web.ErreurMetier;
import fr.strapontin.web.LecturesParalleles;
import fr.strapontin.web.admin.WorkerProxyService;
import fr.strapontin.web.concert.FiltreConcerts;
import fr.strapontin.web.concert.FiltreConcertsBuilder;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * Service de découverte de concerts par département — les requêtes
 * indépendantes (COUNT, filtres disponibles, sync) sont parallélisées via
 * {@link CompletableFuture} sur des threads virtuels.
 * @since 2.1.0
 * @author Kwaite
 */
@Service
public class DecouverteService {
  // Borne arbitraire : au-delà, aucune page réelle n'existe.
  private static final int PAGE_MAX = 100_000;

  private static final Logger LOG = LoggerFactory.getLogger(DecouverteService.class);
  private static final String CLE_DEPTS = "depts";

  // Vue concerts sans la recherche de la meilleure observation de chaque fiche, que
  // ni le total ni les filtres n'utilisent ; même règle de classification.
  /* package-private : comparée à la vue par les tests. */
  static final String FICHES_SANS_PUBLICATION =
      """
      (SELECT ev.id, ev.date, ev.dept, ev.disponible, ev.genre,
              COALESCE(m.classification, ev.classification) AS classification
       FROM evenements ev
       LEFT JOIN (
         SELECT DISTINCT ON (artiste_id) artiste_id, classification
         FROM evenements
         WHERE artiste_id IS NOT NULL AND classification IS NOT NULL
         GROUP BY artiste_id, classification
         ORDER BY artiste_id, count(*) DESC, classification
       ) m ON m.artiste_id = ev.artiste_id
       WHERE ev.decision_admin IS DISTINCT FROM 'ecartee')
      """;

  private final NamedParameterJdbcTemplate jdbc;
  private final RestClient restClient;

  /**
   * @param jdbc accès JDBC
   * @param restClient client HTTP partagé (module web), pour déclencher le
   *     worker
   */
  public DecouverteService(final NamedParameterJdbcTemplate jdbc, final RestClient restClient) {
    this.jdbc = jdbc;
    this.restClient = restClient;
  }

  /**
   * Retourne les concerts filtrés par département et critères (COUNT,
   * filtres disponibles et sync calculés en parallèle de la requête
   * principale).
   * @param userId identifiant de l'utilisateur (départements par défaut)
   * @param filtre critères ; {@code depts} null = ceux de l'utilisateur
   * @return réponse paginée avec filtres disponibles
   */
  @SuppressWarnings("PMD.ParametreObjetSansRequireNonNull")
  public ReponseDecouverte decouvrir(final String userId, final FiltreConcerts filtre) {
    final LocalDate aujourd8 = LocalDate.now();
    if (filtre.page() > PAGE_MAX) {
      throw new ErreurMetier("Numéro de page invalide.");
    }
    final int pageNum = Math.max(0, filtre.page());

    final List<String> deptsUtilisateur = lireDeptsUtilisateur(userId);
    final List<String> deptsActifs =
        (filtre.depts() == null || filtre.depts().isEmpty()) ? deptsUtilisateur : filtre.depts();

    final Map<String, Object> params = new HashMap<>();
    params.put("limit", CONCERTS_PAR_PAGE);
    params.put("offset", pageNum * CONCERTS_PAR_PAGE);
    final String rechercheNorm = FiltreConcertsBuilder.tronquer(filtre.recherche(), 100);
    final String genreStr = FiltreConcertsBuilder.tronquer(filtre.genre(), 50);
    final StringBuilder where =
        construireFiltresWhere(
            deptsActifs,
            rechercheNorm,
            filtre.mois(),
            genreStr,
            filtre.classification(),
            aujourd8,
            params);
    final String orderBy = FiltreConcertsBuilder.clauseTri(filtre.tri());

    final RequetesParalleles futures =
        lancerRequetesParalleles(where, params, deptsActifs, aujourd8);
    final List<ConcertDecouverte> concerts = chargerConcerts(where, orderBy, params);

    final int total = futures.total().join();
    final FiltresDisponibles filtresDisponibles = futures.filtres().join();
    final Instant syncTs = futures.syncTs().join();
    final List<SyncDept> syncParDept = futures.syncParDept().join();

    return new ReponseDecouverte(
        concerts,
        pageNum,
        Math.max(1, (int) Math.ceil((double) total / CONCERTS_PAR_PAGE)),
        total,
        filtresDisponibles.genres(),
        filtresDisponibles.classifications(),
        filtresDisponibles.mois(),
        deptsUtilisateur,
        syncTs,
        syncParDept);
  }

  private record RequetesParalleles(
      CompletableFuture<Integer> total,
      CompletableFuture<FiltresDisponibles> filtres,
      CompletableFuture<Instant> syncTs,
      CompletableFuture<List<SyncDept>> syncParDept) {}

  // Requêtes indépendantes lancées en parallèle pendant l'exécution de la
  // requête principale
  private RequetesParalleles lancerRequetesParalleles(
      final StringBuilder where,
      final Map<String, Object> params,
      final List<String> deptsActifs,
      final LocalDate aujourd8) {
    final Map<String, Object> countParams = new HashMap<>(params);
    countParams.remove("limit");
    countParams.remove("offset");

    final Map<String, Object> baseParams = new HashMap<>();
    baseParams.put("aujourd8", aujourd8);
    final StringBuilder whereBase =
        new StringBuilder(100).append("c.date >= :aujourd8 AND c.disponible = true");
    if (!deptsActifs.isEmpty()) {
      whereBase.append(" AND c.dept = ANY(:depts)");
      baseParams.put(CLE_DEPTS, deptsActifs.toArray(String[]::new));
    }

    return new RequetesParalleles(
        LecturesParalleles.lancer(() -> compterTotal(where, countParams)),
        LecturesParalleles.lancer(() -> chargerFiltresDisponibles(whereBase, baseParams)),
        LecturesParalleles.lancer(this::lireDerniereSync),
        LecturesParalleles.lancer(() -> lireSyncParDept(deptsActifs)));
  }

  private List<ConcertDecouverte> chargerConcerts(
      final StringBuilder where, final String orderBy, final Map<String, Object> params) {
    return jdbc.query(
        """
        SELECT c.id, COALESCE(a.nom, c.artiste) AS artiste, c.date::text, c.heure::text,
               c.salle, c.ville, c.dept, c.url, c.classification, c.genre, c.statut, c.first_seen,
               c.date_a_confirmer
        FROM concerts c
        LEFT JOIN artistes a ON a.id = c.artiste_id
        WHERE %s
        ORDER BY %s
        LIMIT :limit OFFSET :offset
        """
            .formatted(where, orderBy),
        params,
        (rs, _) ->
            new ConcertDecouverte(
                rs.getString("id"),
                rs.getString("artiste"),
                rs.getString("date"),
                rs.getString("heure"),
                rs.getString("salle"),
                rs.getString("ville"),
                rs.getString("dept"),
                rs.getString("url"),
                rs.getString("classification"),
                rs.getString("genre"),
                rs.getString("statut"),
                rs.getTimestamp("first_seen") != null
                    ? rs.getTimestamp("first_seen").toInstant()
                    : null,
                rs.getBoolean("date_a_confirmer")));
  }

  /**
   * Déclenche un fetch régional via le worker.
   *
   * @return 200 si déclenché, 503 si le worker est inaccessible
   */
  // Frontière : l'échec est journalisé et l'appelant reçoit un repli.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public ResponseEntity<Map<String, Object>> fetcher() {
    try {
      restClient.post().uri("http://localhost:8081/trigger/tout").retrieve().toBodilessEntity();
      return ResponseEntity.ok(Map.of("statut", "déclenché"));
    } catch (RestClientResponseException e) {
      final Map<String, Object> erreur = new HashMap<>();
      LOG.warn("Erreur du worker (découverte) statut={}", e.getStatusCode().value());
      erreur.put("erreur", WorkerProxyService.MESSAGE_EN_ERREUR);
      return ResponseEntity.status(503).body(erreur);
    } catch (Exception e) {
      LOG.warn("Erreur appel worker trigger (découverte)", e);
      final Map<String, Object> erreur = new HashMap<>();
      erreur.put("erreur", WorkerProxyService.MESSAGE_INJOIGNABLE);
      return ResponseEntity.status(503).body(erreur);
    }
  }

  // La recherche texte porte sur l'artiste et la salle affichés, lus par la vue.
  private int compterTotal(final StringBuilder where, final Map<String, Object> params) {
    final String fiches = params.containsKey("q") ? "concerts" : FICHES_SANS_PUBLICATION;
    return Objects.requireNonNullElse(
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM " + fiches + " c WHERE " + where,
            new HashMap<>(params),
            Integer.class),
        0);
  }

  private FiltresDisponibles chargerFiltresDisponibles(
      final StringBuilder whereBase, final Map<String, Object> baseParams) {
    final String sql =
        """
        WITH base AS (
          SELECT c.genre, to_char(c.date, 'YYYY-MM') AS mois, c.classification
          FROM %s c
          WHERE %s
        )
        SELECT 'genre'          AS type, genre          AS valeur
          FROM (SELECT DISTINCT genre FROM base WHERE genre IS NOT NULL) g
        UNION ALL
        SELECT 'mois'           AS type, mois           AS valeur
          FROM (SELECT DISTINCT mois FROM base) m
        UNION ALL
        SELECT 'classification' AS type, classification AS valeur
          FROM (SELECT DISTINCT classification FROM base WHERE classification IS NOT NULL) cl
        ORDER BY type, valeur
        """
            .formatted(FICHES_SANS_PUBLICATION, whereBase);

    final List<String> genres = new ArrayList<>();
    final List<String> mois = new ArrayList<>();
    final List<String> classifications = new ArrayList<>();
    jdbc.query(
        sql,
        new HashMap<>(baseParams),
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

  private Instant lireDerniereSync() {
    return jdbc.queryForObject(
        "SELECT MAX(derniere_exec) FROM fetch_jobs WHERE type_job = 'fetch:region'"
            + " AND derniere_exec IS NOT NULL",
        Map.of(),
        Instant.class);
  }

  private List<SyncDept> lireSyncParDept(final List<String> deptsActifs) {
    if (deptsActifs.isEmpty()) {
      return List.of();
    }
    return jdbc.query(
        "SELECT dept, MAX(updated_at) AS derniere_sync FROM evenements"
            + " WHERE dept = ANY(:depts) GROUP BY dept",
        Map.of(CLE_DEPTS, deptsActifs.toArray(String[]::new)),
        (rs, _) -> {
          final Object derniereSyncBrute = rs.getObject("derniere_sync");
          return new SyncDept(
              rs.getString("dept"),
              derniereSyncBrute != null
                  ? ((java.sql.Timestamp) derniereSyncBrute).toInstant()
                  : null);
        });
  }

  private StringBuilder construireFiltresWhere(
      final List<String> deptsActifs,
      final String rechercheNorm,
      final String mois,
      final String genreStr,
      final String classification,
      final LocalDate aujourd8,
      final Map<String, Object> params) {
    final StringBuilder where =
        new StringBuilder(400).append("c.date >= :aujourd8 AND c.disponible = true");
    params.put("aujourd8", aujourd8);
    if (!deptsActifs.isEmpty()) {
      where.append(" AND c.dept = ANY(:depts)");
      params.put(CLE_DEPTS, deptsActifs.toArray(String[]::new));
    }
    if (!rechercheNorm.isEmpty()) {
      // Préfiltre sur les observations (index trigramme) : évite d'évaluer la vue
      // pour chaque fiche, qui ne correspond que si l'une d'elles correspond.
      where.append(
          " AND c.id IN (SELECT o.evenement_id FROM observations o"
              + " WHERE o.artiste_brut ILIKE :q OR o.salle_brut ILIKE :q)"
              + " AND (c.artiste ILIKE :q OR c.salle ILIKE :q)");
      params.put("q", "%" + rechercheNorm + "%");
    }
    FiltreConcertsBuilder.appliquerMois(where, params, mois);
    FiltreConcertsBuilder.appliquerGenre(where, params, genreStr);
    FiltreConcertsBuilder.appliquerClassification(where, params, classification);
    return where;
  }

  // Frontière : l'échec est journalisé et l'appelant reçoit un repli.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private List<String> lireDeptsUtilisateur(final String userId) {
    final List<String[]> lignes =
        jdbc.query(
            "SELECT departements FROM user_config WHERE user_id = :userId",
            Map.of("userId", userId),
            (rs, _) -> {
              try {
                return rs.getArray("departements") != null
                    ? (String[]) rs.getArray("departements").getArray()
                    : new String[0];
              } catch (Exception _) {
                return new String[0];
              }
            });
    return lignes.isEmpty() ? List.of() : Arrays.asList(lignes.get(0));
  }

  private record FiltresDisponibles(
      List<String> genres, List<String> mois, List<String> classifications) {}
}
