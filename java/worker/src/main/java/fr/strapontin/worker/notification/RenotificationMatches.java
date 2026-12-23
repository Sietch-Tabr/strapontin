/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.notification;

import java.util.Map;
import java.util.Objects;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Remet au digest un match déjà notifié dont la séance a changé de statut :
 * prévente ouverte à la vente, séance annulée ou probablement annulée, séance
 * remise en vente après une annulation annoncée.
 *
 * @since 3.2.3
 * @author Kwaite
 */
@Component
public class RenotificationMatches {

  private static final String CLE_USER_ID = "userId";

  private final NamedParameterJdbcTemplate jdbc;

  /**
   * @param jdbc accès JDBC
   */
  public RenotificationMatches(final NamedParameterJdbcTemplate jdbc) {
    this.jdbc = Objects.requireNonNull(jdbc);
  }

  /**
   * Remet au digest les matches d'un utilisateur dont le statut annoncé n'est
   * plus d'actualité, et les remet à non lus ; un match masqué n'est jamais
   * remis.
   * @param userId identifiant de l'utilisateur
   */
  public void reinitialiser(final String userId) {
    Objects.requireNonNull(userId);
    reinitialiserPreventesOuvertes(userId);
    reinitialiserAnnulations(userId);
    reinitialiserRemisesEnVente(userId);
  }

  private void reinitialiserPreventesOuvertes(final String userId) {
    jdbc.update(
        """
        UPDATE user_matches um
        SET notification_envoyee_le = NULL, statut_notifie = NULL, vu_le = NULL
        FROM concerts c
        WHERE c.id = um.concert_id
          AND um.user_id = :userId
          AND um.statut_notifie = 'presale'
          AND um.masque_le IS NULL
          AND (c.statut IS NULL OR c.statut = 'onsale')
        """,
        Map.of(CLE_USER_ID, userId));
  }

  private void reinitialiserRemisesEnVente(final String userId) {
    jdbc.update(
        """
        UPDATE user_matches um
        SET notification_envoyee_le = NULL, statut_notifie = NULL, vu_le = NULL
        FROM concerts c JOIN evenements ev ON ev.id = c.id
        WHERE c.id = um.concert_id
          AND um.user_id = :userId
          AND um.annonce_envoyee
          AND um.masque_le IS NULL
          AND c.date >= CURRENT_DATE
          AND um.statut_notifie IN ('cancelled', 'cancelled_incertain')
          AND COALESCE(%s, 'onsale') IN ('onsale', 'presale')
        """
            .formatted(StatutNotification.SQL_STATUT_ANNONCE),
        Map.of(CLE_USER_ID, userId));
  }

  // Une fois par statut (statut_notifie garde le dernier annoncé), aux seuls
  // comptes qui suivent l'artiste : un suivi de salle n'est jamais prévenu.
  private void reinitialiserAnnulations(final String userId) {
    jdbc.update(
        """
        UPDATE user_matches um
        SET notification_envoyee_le = NULL, vu_le = NULL
        FROM concerts c JOIN evenements ev ON ev.id = c.id
        WHERE c.id = um.concert_id
          AND um.user_id = :userId
          AND um.annonce_envoyee
          AND um.notification_envoyee_le IS NOT NULL
          AND um.masque_le IS NULL
          AND c.date >= CURRENT_DATE
          AND %1$s
          AND %2$s IN ('cancelled', 'cancelled_incertain')
          AND um.statut_notifie IS DISTINCT FROM %2$s
        """
            .formatted(SuiviArtisteSql.SUIT_L_ARTISTE, StatutNotification.SQL_STATUT_ANNONCE),
        Map.of(CLE_USER_ID, userId));
  }
}
