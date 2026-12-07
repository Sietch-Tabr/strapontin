/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.email;

import java.util.Map;
import java.util.Objects;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Mémoire des événements Resend déjà traités, par identifiant Svix : un
 * événement rejoué ne déclenche pas une seconde alerte.
 * @since 3.2.3
 * @author Kwaite
 */
@Component
public class EvenementsWebhookRecus {

  private final NamedParameterJdbcTemplate jdbc;

  /**
   * @param jdbc accès à la table {@code webhooks_resend_recus}
   */
  public EvenementsWebhookRecus(final NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Indique si l'événement a déjà été traité jusqu'au bout.
   * @param svixId identifiant Svix de l'événement
   * @return vrai si le traitement de cet événement est déjà enregistré
   */
  public boolean dejaTraite(final String svixId) {
    Objects.requireNonNull(svixId, "svixId");
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            "SELECT EXISTS (SELECT 1 FROM webhooks_resend_recus WHERE svix_id = :id)",
            Map.of("id", svixId),
            Boolean.class));
  }

  /**
   * Enregistre un événement traité jusqu'au bout et purge les plus anciens
   * (plus de 7 jours). Un événement dont le traitement a échoué n'est pas
   * enregistré : son rejeu est traité.
   * @param svixId identifiant Svix de l'événement
   */
  public void marquerTraite(final String svixId) {
    Objects.requireNonNull(svixId, "svixId");
    jdbc.update(
        "DELETE FROM webhooks_resend_recus WHERE recu_le < now() - interval '7 days'", Map.of());
    jdbc.update(
        "INSERT INTO webhooks_resend_recus (svix_id) VALUES (:id) ON CONFLICT DO NOTHING",
        Map.of("id", svixId));
  }
}
