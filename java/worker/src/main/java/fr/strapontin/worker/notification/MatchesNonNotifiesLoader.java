/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.notification;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.jdbc.core.namedparam.EmptySqlParameterSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Chargement et regroupement par utilisateur des {@code user_matches}
 * non notifiés — extrait de {@link NotificationDigestService}.
 * @since 2.9.1
 * @author Kwaite
 */
class MatchesNonNotifiesLoader {

  private static final String SUIT_LA_SALLE =
      """
      EXISTS (SELECT 1 FROM user_salles us
              WHERE us.user_id = um.user_id
                AND (us.salle_id = c.salle_id
                     OR us.salle_id = (SELECT s.salle_parent_id FROM salles s
                                       WHERE s.id = c.salle_id)))
      """;

  private static final String SQL_MATCHES_NON_NOTIFIES =
      """
      SELECT um.user_id, u.email, CAST(c.id AS text) AS concert_id,
             COALESCE(a.nom, c.artiste) || %4$s AS artiste,
             CAST(c.date AS text) AS date, c.salle, c.ville, c.url, c.artiste_norm,
             %1$s AS statut, c.date_a_confirmer,
             uc.notif_artistes, uc.notif_salles,
             uc.notif_artistes_push, uc.notif_salles_push,
             uc.frequence_notifications::text AS frequence_notifications,
             (%3$s) AS canal_perdu, uc.cause_dernier_retrait_appareil AS cause_canal_perdu,
             CASE WHEN NOT (%2$s) THEN 'SALLE' WHEN %5$s THEN 'ARTISTE_ET_SALLE'
                  ELSE 'ARTISTE' END AS source,
             CASE WHEN um.notification_envoyee_le IS NOT NULL
                  THEN um.canal_a_reprendre END AS canal_seul
      FROM user_matches um
      JOIN concerts    c  ON c.id      = um.concert_id
      JOIN evenements  ev ON ev.id     = c.id
      LEFT JOIN artistes a ON a.id = c.artiste_id
      JOIN users       u  ON u.id      = um.user_id
      JOIN user_config uc ON uc.user_id = um.user_id
      WHERE (um.notification_envoyee_le IS NULL OR um.canal_a_reprendre IS NOT NULL)
        AND um.masque_le  IS NULL
        AND ev.date >= CURRENT_DATE
        AND uc.frequence_notifications = CAST(:frequence AS frequence_notif)
        AND (
          ((uc.notif_artistes = true OR uc.notif_artistes_push = true) AND %2$s)
          OR
          ((uc.notif_salles = true OR uc.notif_salles_push = true) AND %5$s)
        )
      ORDER BY um.user_id, c.date
      """
          .formatted(
              StatutNotification.SQL_STATUT_ANNONCE,
              SuiviArtisteSql.SUIT_L_ARTISTE,
              SignalementCanalPerdu.A_SIGNALER_SQL,
              SuiviArtisteSql.AVEC_ARTISTES_DU_PLATEAU,
              SUIT_LA_SALLE);

  // Sans exclusion, deux jobs envoient avant que l'un ait marqué.
  private final ReentrantLock verrouEnvoi = new ReentrantLock();
  private final NamedParameterJdbcTemplate jdbc;

  /* package-private : instancié uniquement par NotificationDigestService (même
   * package). */
  MatchesNonNotifiesLoader(final NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Matches à envoyer, par utilisateur.
   *
   * @param emailsUtilisateurs email de chaque utilisateur concerné
   * @param configsUtilisateurs préférences de notification de chaque utilisateur
   * @param parUtilisateur concerts non notifiés, groupés par utilisateur
   * @param canauxSeuls canal restant dû des concerts déjà reçus sur l'autre
   */
  /* package-private : type de retour interne, utilisé par
   * NotificationDigestService (même package). */
  record MatchesGroupes(
      Map<String, String> emailsUtilisateurs,
      Map<String, NotificationDigestService.ConfigNotifUser> configsUtilisateurs,
      Map<String, List<NotificationDigestService.ConcertNotif>> parUtilisateur,
      Map<String, CanauxDigest.Canal> canauxSeuls) {}

  /**
   * @param frequence {@code "temps_reel"}, {@code "quotidien"} ou
   *     {@code "hebdomadaire"}
   * @return les matches non notifiés, annulations comprises, groupés par utilisateur
   */
  /* package-private : appelé par NotificationDigestService (même package). */
  MatchesGroupes charger(final String frequence) {
    abandonnerCanauxCoupes();
    final List<Map<String, Object>> lignes =
        jdbc.queryForList(SQL_MATCHES_NON_NOTIFIES, Map.of("frequence", frequence));
    return regrouperLignesParUtilisateur(lignes);
  }

  // Un canal que l'utilisateur a coupé ne sera jamais rattrapé.
  private void abandonnerCanauxCoupes() {
    jdbc.update(
        """
        UPDATE user_matches um SET canal_a_reprendre = NULL
        FROM user_config uc
        WHERE uc.user_id = um.user_id AND um.canal_a_reprendre IS NOT NULL
          AND ((um.canal_a_reprendre = 'EMAIL' AND NOT (uc.notif_artistes OR uc.notif_salles))
            OR (um.canal_a_reprendre = 'PUSH'
              AND (NOT (uc.notif_artistes_push OR uc.notif_salles_push)
                OR NOT EXISTS (SELECT 1 FROM push_abonnements p WHERE p.user_id = um.user_id))))
        """,
        EmptySqlParameterSource.INSTANCE);
  }

  private MatchesGroupes regrouperLignesParUtilisateur(final List<Map<String, Object>> lignes) {
    final Map<String, String> emailsUtilisateurs = new LinkedHashMap<>();
    final Map<String, NotificationDigestService.ConfigNotifUser> configsUtilisateurs =
        new LinkedHashMap<>();
    final Map<String, List<NotificationDigestService.ConcertNotif>> parUtilisateur =
        new LinkedHashMap<>();
    final Map<String, CanauxDigest.Canal> canauxSeuls = new LinkedHashMap<>();
    for (final Map<String, Object> ligne : lignes) {
      final String userId = (String) ligne.get("user_id");
      final String canalSeul = (String) ligne.get("canal_seul");
      if (canalSeul != null) {
        canauxSeuls.put(
            CanauxDigest.cle(userId, (String) ligne.get("concert_id")),
            CanauxDigest.Canal.valueOf(canalSeul));
      }
      emailsUtilisateurs.putIfAbsent(userId, (String) ligne.get("email"));
      configsUtilisateurs.putIfAbsent(
          userId,
          new NotificationDigestService.ConfigNotifUser(
              Boolean.TRUE.equals(ligne.get("notif_artistes")),
              Boolean.TRUE.equals(ligne.get("notif_salles")),
              Boolean.TRUE.equals(ligne.get("notif_artistes_push")),
              Boolean.TRUE.equals(ligne.get("notif_salles_push")),
              (String) ligne.get("frequence_notifications"),
              Boolean.TRUE.equals(ligne.get("canal_perdu")),
              (String) ligne.get("cause_canal_perdu")));
      parUtilisateur
          .computeIfAbsent(userId, _ -> new ArrayList<>())
          .add(
              new NotificationDigestService.ConcertNotif(
                  (String) ligne.get("artiste"),
                  (String) ligne.get("date"),
                  (String) ligne.get("salle"),
                  (String) ligne.get("ville"),
                  (String) ligne.get("url"),
                  (String) ligne.get("concert_id"),
                  (String) ligne.get("artiste_norm"),
                  (String) ligne.get("source"),
                  (String) ligne.get("statut"),
                  Boolean.TRUE.equals(ligne.get("date_a_confirmer"))));
    }
    return new MatchesGroupes(emailsUtilisateurs, configsUtilisateurs, parUtilisateur, canauxSeuls);
  }

  /* package-private : appelé par NotificationDigestService (même package). */
  int marquerNotifies(final String userId, final List<String> concertIds) {
    return jdbc.update(
        """
        UPDATE user_matches um
        SET notification_envoyee_le = :maintenant, annonce_envoyee = true,
            statut_notifie = %s, canal_a_reprendre = NULL
        FROM concerts c JOIN evenements ev ON ev.id = c.id
        WHERE c.id = um.concert_id
          AND um.user_id = :userId
          AND um.concert_id IN (:concertIds)
        """
            .formatted(StatutNotification.SQL_STATUT_ANNONCE),
        new MapSqlParameterSource()
            .addValue("userId", userId)
            // pgjdbc n'infère pas le type d'un Instant nu en bind : seul
            // OffsetDateTime est géré automatiquement en écriture.
            .addValue("maintenant", Instant.now().atOffset(java.time.ZoneOffset.UTC))
            .addValue("concertIds", concertIds.stream().map(UUID::fromString).distinct().toList()));
  }

  /* package-private : appelé par NotificationDigestService (même package). */
  void retenirCanalEnEchec(
      final String userId, final List<String> concertIds, final CanauxDigest.Canal canal) {
    jdbc.update(
        "UPDATE user_matches SET canal_a_reprendre = :canal"
            + " WHERE user_id = :userId AND concert_id IN (:concertIds)",
        new MapSqlParameterSource()
            .addValue("userId", userId)
            .addValue("canal", canal.name())
            .addValue("concertIds", concertIds.stream().map(UUID::fromString).distinct().toList()));
  }

  /* package-private : appelé par NotificationDigestService. */
  void sansConcurrence(final Runnable envoi) {
    verrouEnvoi.lock();
    try {
      envoi.run();
    } finally {
      verrouEnvoi.unlock();
    }
  }
}
