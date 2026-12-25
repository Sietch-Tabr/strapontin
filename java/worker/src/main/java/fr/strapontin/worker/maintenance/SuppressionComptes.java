/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.maintenance;

import java.util.Map;
import java.util.Objects;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Suppression de comptes par les purges automatiques : l'adresse d'un compte
 * supprimé ne doit pas survivre dans les invitations.
 *
 * @since 3.2.8
 * @author Kwaite
 */
final class SuppressionComptes {

  private SuppressionComptes() {}

  /**
   * @param jdbc accès à la base
   * @param condition condition SQL constante sur {@code users}
   * @param parametres paramètres nommés de la condition
   * @return le nombre de comptes supprimés
   */
  /* package-private : appelé par WorkerPurgeService (même package). */
  static int supprimer(
      final NamedParameterJdbcTemplate jdbc,
      final String condition,
      final Map<String, Object> parametres) {
    Objects.requireNonNull(jdbc, "jdbc");
    Objects.requireNonNull(condition, "condition");
    Objects.requireNonNull(parametres, "parametres");
    return Objects.requireNonNullElse(
        jdbc.queryForObject(
            "WITH supprime AS (DELETE FROM users WHERE "
                + condition
                + " RETURNING email),"
                + " invitations AS (DELETE FROM invitations_utilisateurs i USING supprime s"
                + " WHERE lower(i.email) = lower(s.email))"
                + " SELECT count(*) FROM supprime",
            parametres,
            Integer.class),
        0);
  }

  /**
   * Efface les invitations expirées ou annulées depuis plus de 30 jours, avec
   * l'adresse de la personne invitée.
   *
   * @param jdbc accès à la base
   * @return le nombre d'invitations effacées
   */
  /* package-private : appelé par WorkerPurgeService (même package). */
  static int purgerInvitationsPerimees(final NamedParameterJdbcTemplate jdbc) {
    Objects.requireNonNull(jdbc, "jdbc");
    return jdbc.update(
        "DELETE FROM invitations_utilisateurs WHERE active_le IS NULL"
            + " AND COALESCE(annulee_le, expire_le) < now() - interval '30 days'",
        Map.of());
  }
}
