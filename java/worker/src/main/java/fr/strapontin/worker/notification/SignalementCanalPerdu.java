/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.notification;

import fr.strapontin.core.CanalNotificationPerdu;
import java.util.Objects;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Signalement, une fois par perte, d'un dernier appareil push retiré : la
 * condition qui le désigne et sa trace. Le message le porte, seul ou dans le
 * digest du même cycle.
 * @since 3.2.3
 * @author Kwaite
 */
final class SignalementCanalPerdu {

  /* package-private : utilisé par les requêtes de notification (même package). */
  static final String A_SIGNALER_SQL =
      "uc.avertissement_canal_perdu_le IS NULL AND (" + CanalNotificationPerdu.CONDITION_SQL + ")";

  private final NamedParameterJdbcTemplate jdbc;

  /* package-private : instancié par les services de notification (même package). */
  SignalementCanalPerdu(final NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * @param userId compte dont l'utilisateur vient d'être prévenu
   */
  /* package-private : appelé par les services de notification (même package). */
  void marquerSignale(final String userId) {
    Objects.requireNonNull(userId, "userId");
    jdbc.update(
        "UPDATE user_config SET avertissement_canal_perdu_le = now()"
            + " WHERE user_id = :userId AND avertissement_canal_perdu_le IS NULL",
        new MapSqlParameterSource("userId", userId));
  }
}
