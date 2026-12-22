/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.persister;

import fr.strapontin.worker.notification.RenotificationMatches;
import fr.strapontin.worker.notification.SuiviArtisteSql;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Service de recalcul des correspondances utilisateurs ({@code
 * user_matches}) — un thread virtuel par utilisateur, chacun dans
 * sa propre transaction.
 * @since 2.0.0
 * @author Kwaite
 */
@Service
public class RecalculerMatchesService {

  // Chaque recalcul tient une connexion : le reste du pool reste disponible.
  private static final int RECALCULS_SIMULTANES = 4;

  private static final Logger LOG = LoggerFactory.getLogger(RecalculerMatchesService.class);
  private static final String CLE_USER_ID = "userId";

  /**
   * Exclut une fiche package Ticketmaster (URL {@code /pack/}) tant qu'aucune
   * fiche normale du même événement réel (même artiste/salle/date) n'existe
   * dans la vue {@code concerts} — elle redevient visible dès qu'une fiche
   * normale apparaît.
   */
  // Tête d'affiche, ou autre artiste du plateau d'une soirée partagée.
  private static final String SQL_ARTISTE_A_L_AFFICHE =
      "(c.artiste_id IN (:artisteIds) OR EXISTS (SELECT 1 FROM evenement_artistes ea"
          + " WHERE ea.evenement_id = c.id AND ea.artiste_id IN (:artisteIds)))";

  private static final String SQL_PAS_PACKAGE_ISOLE =
      " AND (c.url IS NULL OR c.url !~* '/pack/' OR EXISTS ("
          + "   SELECT 1 FROM concerts c2"
          + "   WHERE c2.artiste_id = c.artiste_id AND c2.salle_id = c.salle_id"
          + "     AND c2.date = c.date AND c2.id != c.id"
          + "     AND (c2.url IS NULL OR c2.url !~* '/pack/')"
          + " ))";

  private final NamedParameterJdbcTemplate jdbc;
  private final TransactionTemplate txParUser;
  private final RenotificationMatches renotification;

  /**
   * @param jdbc accès JDBC
   * @param txManager gestionnaire de transactions (transaction par utilisateur)
   * @param renotification remise au digest des matches dont le statut a changé
   */
  public RecalculerMatchesService(
      final NamedParameterJdbcTemplate jdbc,
      final PlatformTransactionManager txManager,
      final RenotificationMatches renotification) {
    this.jdbc = jdbc;
    this.txParUser = new TransactionTemplate(txManager);
    this.renotification = renotification;
  }

  /**
   * Recalcule les matches, en parallèle (thread virtuel par
   * utilisateur, transaction isolée — un échec n'interrompt pas
   * les autres).
   * @param userIds IDs à recalculer, ou {@code null} pour tous
   * @return nombre d'utilisateurs traités
   */
  // Tâche planifiée : l'erreur est journalisée, le cycle continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public int recalculerMatches(final List<String> userIds) {
    relierArtistesDesPlateaux();
    final Set<String> usersAvecArtistes =
        new LinkedHashSet<>(
            jdbc.queryForList(
                "SELECT DISTINCT user_id FROM user_artistes", Map.of(), String.class));
    final Set<String> usersAvecSalles =
        new LinkedHashSet<>(
            jdbc.queryForList("SELECT DISTINCT user_id FROM user_salles", Map.of(), String.class));

    final Set<String> usersSet = new LinkedHashSet<>();
    usersSet.addAll(usersAvecArtistes);
    usersSet.addAll(usersAvecSalles);

    final List<String> usersARecalculer =
        userIds != null
            ? userIds.stream().filter(usersSet::contains).toList()
            : new ArrayList<>(usersSet);

    final String aujourdhui = LocalDate.now().toString();

    final ExecutorService executor =
        Executors.newFixedThreadPool(RECALCULS_SIMULTANES, Thread.ofVirtual().factory());
    try (executor) {
      final List<CompletableFuture<Void>> futures =
          usersARecalculer.stream()
              .map(userId ->
                  CompletableFuture.runAsync(
                      () -> {
                        try {
                          txParUser.executeWithoutResult(
                              _ -> recalculerPourUser(userId, aujourdhui));
                        } catch (Exception e) {
                          LOG.error("erreur recalcul userId={} : {}", userId, e.getMessage(), e);
                        }
                      },
                      executor))
              .toList();
      CompletableFuture.allOf(futures.toArray(CompletableFuture<?>[]::new)).join();
    }

    purgerMatchesOrphelins(usersSet);
    return usersARecalculer.size();
  }

  // Un artiste du plateau entre au référentiel quand un utilisateur le suit,
  // souvent après l'enregistrement de la soirée.
  private void relierArtistesDesPlateaux() {
    jdbc.update(
        "UPDATE evenement_artistes ea SET artiste_id = a.id FROM artistes a"
            + " WHERE ea.artiste_id IS NULL AND a.nom_norm = ea.artiste_norm",
        Map.of());
  }

  private void recalculerPourUser(final String userId, final String aujourdhui) {
    final List<UUID> artisteIds =
        jdbc.queryForList(
            "SELECT artiste_id FROM user_artistes WHERE user_id = :userId",
            Map.of(CLE_USER_ID, userId),
            UUID.class);

    final List<UUID> salleIds =
        jdbc.queryForList(
            "SELECT salle_id FROM user_salles WHERE user_id = :userId",
            Map.of(CLE_USER_ID, userId),
            UUID.class);

    if (artisteIds.isEmpty() && salleIds.isEmpty()) {
      return;
    }

    final List<String> departements = obtenirDepartementsUser(userId);
    final Set<UUID> concertIds = new LinkedHashSet<>();

    if (!artisteIds.isEmpty()) {
      concertIds.addAll(rechercherConcertsParArtistes(artisteIds, departements, aujourdhui));
    }

    if (!salleIds.isEmpty()) {
      concertIds.addAll(rechercherConcertsParSalles(salleIds, aujourdhui));
    }

    if (concertIds.isEmpty()) {
      jdbc.update("DELETE FROM user_matches WHERE user_id = :userId", Map.of(CLE_USER_ID, userId));
      LOG.info("matches supprimés userId={} aucun concert correspondant", userId);
      return;
    }

    supprimerMatchesPetimes(userId, concertIds);
    final List<UUID> nouveaux = insererNouveauxMatches(userId, concertIds);
    marquerIndisponiblesCommeLus(userId, concertIds, nouveaux);
    renotification.reinitialiser(userId);

    LOG.info("matches recalculés userId={} matches={}", userId, concertIds.size());
  }

  // Tâche planifiée : l'erreur est journalisée, le cycle continue.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private List<String> obtenirDepartementsUser(final String userId) {
    try {
      final String[] depts =
          jdbc.queryForObject(
              "SELECT departements FROM user_config WHERE user_id = :userId",
              Map.of(CLE_USER_ID, userId),
              (rs, _) -> (String[]) rs.getArray("departements").getArray());
      return List.of(depts);
    } catch (Exception _) {
      return List.of();
    }
  }

  private List<UUID> rechercherConcertsParArtistes(
      final List<UUID> artisteIds, final List<String> departements, final String aujourdhui) {
    final Map<String, Object> params = new HashMap<>();
    params.put("artisteIds", artisteIds);
    params.put("aujourdhui", LocalDate.parse(aujourdhui));

    final String sql;
    if (departements.isEmpty()) {
      sql =
          "SELECT DISTINCT c.id FROM concerts c"
              + " WHERE "
              + SQL_ARTISTE_A_L_AFFICHE
              + " AND c.date >= :aujourdhui"
              + SQL_PAS_PACKAGE_ISOLE;
    } else {
      params.put("departements", departements);
      sql =
          "SELECT DISTINCT c.id FROM concerts c"
              + " WHERE "
              + SQL_ARTISTE_A_L_AFFICHE
              + " AND c.date >= :aujourdhui"
              + " AND c.dept = ANY(ARRAY[:departements])"
              + SQL_PAS_PACKAGE_ISOLE;
    }
    return jdbc.queryForList(sql, params, UUID.class);
  }

  /**
   * Suivre le complexe (salle parent) doit aussi remonter les concerts de ses
   * sous-salles — un nom sans qualificatif (voir ResolveurSalleParConcert)
   * résout précisément vers ce parent, "site, salle non précisée". Suivre une
   * sous-salle précise reste inchangé (pas de remontée aux frères).
   */
  private List<UUID> rechercherConcertsParSalles(
      final List<UUID> salleIds, final String aujourdhui) {
    return jdbc.queryForList(
        "SELECT DISTINCT c.id FROM concerts c"
            + " WHERE (c.salle_id IN (:salleIds)"
            + "        OR c.salle_id IN (SELECT id FROM salles WHERE salle_parent_id IN"
            + " (:salleIds)))"
            + " AND c.date >= :aujourdhui"
            + SQL_PAS_PACKAGE_ISOLE,
        Map.of("salleIds", salleIds, "aujourdhui", LocalDate.parse(aujourdhui)),
        UUID.class);
  }

  private void supprimerMatchesPetimes(final String userId, final Set<UUID> concertIds) {
    jdbc.update(
        "DELETE FROM user_matches WHERE user_id = :userId AND concert_id NOT IN (:concertIds)",
        Map.of(CLE_USER_ID, userId, "concertIds", concertIds));
  }

  private List<UUID> insererNouveauxMatches(final String userId, final Set<UUID> concertIds) {
    return jdbc.queryForList(
        "INSERT INTO user_matches (user_id, concert_id)"
            + " SELECT :userId, id FROM evenements WHERE id IN (:concertIds)"
            + " ON CONFLICT DO NOTHING RETURNING concert_id",
        Map.of(CLE_USER_ID, userId, "concertIds", concertIds),
        UUID.class);
  }

  // Annulation d'un match déjà en attente : il reste au digest, pour l'annoncer.
  private void marquerIndisponiblesCommeLus(
      final String userId, final Set<UUID> concertIds, final List<UUID> nouveaux) {
    jdbc.update(
        """
        UPDATE user_matches um
        SET notification_envoyee_le = now(), vu_le = now()
        WHERE um.user_id = :userId
          AND um.notification_envoyee_le IS NULL
          AND NOT um.annonce_envoyee
          AND um.concert_id IN (
            SELECT c.id FROM concerts c
            WHERE c.id IN (:concertIds)
              AND c.disponible = false
              AND (c.statut <> 'cancelled' OR c.id IN (:nouveaux) OR NOT %s)
          )
        """
            .formatted(SuiviArtisteSql.SUIT_L_ARTISTE),
        Map.of(
            CLE_USER_ID,
            userId,
            "concertIds",
            concertIds,
            "nouveaux",
            // IN () est une erreur de syntaxe : un identifiant qui n'existe pas la remplace.
            nouveaux.isEmpty() ? List.of(new UUID(0, 0)) : nouveaux));
  }

  private void purgerMatchesOrphelins(final Set<String> usersAvecAbonnements) {
    if (usersAvecAbonnements.isEmpty()) {
      jdbc.update("DELETE FROM user_matches", Map.of());
      return;
    }
    final int supprimes =
        jdbc.update(
            "DELETE FROM user_matches WHERE user_id NOT IN (:userIds)",
            Map.of("userIds", usersAvecAbonnements));
    if (supprimes > 0) {
      LOG.info("matches orphelins supprimés count={}", supprimes);
    }
  }
}
