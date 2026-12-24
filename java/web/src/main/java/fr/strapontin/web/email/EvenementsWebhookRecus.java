/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.email;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Mémoire des événements Resend par identifiant Svix : un événement est
 * réservé avant son traitement, de sorte que deux livraisons simultanées ou
 * un rejeu ne déclenchent pas une seconde alerte.
 * @since 3.2.3
 * @author Kwaite
 */
@Component
public class EvenementsWebhookRecus {

  /** Résultat de la réservation d'un événement. */
  public enum Reservation {
    /** Première réception : la trace et l'alerte restent à faire. */
    PREMIERE,
    /** Rejeu d'un événement dont seule l'alerte avait échoué : la trace existe déjà. */
    REPRISE,
    /** Déjà traité, ou en cours de traitement par une autre livraison. */
    REFUSEE
  }

  private static final String ETAT_TERMINE = "termine";
  private static final String ETAT_ECHEC_ALERTE = "echec_alerte";
  private static final String PARAM_ID = "id";

  private final NamedParameterJdbcTemplate jdbc;

  /**
   * @param jdbc accès à la table {@code webhooks_resend_recus}
   */
  public EvenementsWebhookRecus(final NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Réserve l'événement avant son traitement, en une seule instruction : la
   * première livraison l'obtient, une livraison simultanée est refusée. Une
   * réservation restée « en cours » plus de cinq minutes (arrêt du serveur) est
   * reprise, et les lignes de plus de 7 jours sont purgées.
   * @param svixId identifiant Svix de l'événement
   * @return la réservation obtenue, ou {@code REFUSEE}
   */
  public Reservation reserver(final String svixId) {
    Objects.requireNonNull(svixId, PARAM_ID);
    jdbc.update(
        "DELETE FROM webhooks_resend_recus WHERE recu_le < now() - interval '7 days'", Map.of());
    final List<Boolean> premieres =
        jdbc.queryForList(
            """
            INSERT INTO webhooks_resend_recus (svix_id, etat) VALUES (:id, 'en_cours')
            ON CONFLICT (svix_id) DO UPDATE SET etat = 'en_cours', recu_le = now()
            WHERE webhooks_resend_recus.etat = 'echec_alerte'
               OR (webhooks_resend_recus.etat = 'en_cours'
                   AND webhooks_resend_recus.recu_le < now() - interval '5 minutes')
            RETURNING old.etat IS DISTINCT FROM 'echec_alerte' AS premiere
            """,
            Map.of(PARAM_ID, svixId),
            Boolean.class);
    if (premieres.isEmpty()) {
      return Reservation.REFUSEE;
    }
    return premieres.get(0) ? Reservation.PREMIERE : Reservation.REPRISE;
  }

  /**
   * Clôt le traitement d'un événement réservé. Un événement dont l'alerte a
   * échoué reste rejouable (la trace déjà écrite ne l'est pas deux fois).
   * @param svixId identifiant Svix de l'événement
   * @param abouti vrai si le traitement est allé au bout
   */
  public void terminer(final String svixId, final boolean abouti) {
    Objects.requireNonNull(svixId, PARAM_ID);
    jdbc.update(
        "UPDATE webhooks_resend_recus SET etat = :etat WHERE svix_id = :id",
        Map.of(PARAM_ID, svixId, "etat", abouti ? ETAT_TERMINE : ETAT_ECHEC_ALERTE));
  }

  /**
   * Libère la réservation d'un événement dont la trace n'a pas pu être écrite : la
   * relivraison suivante est traitée comme une première.
   *
   * @param svixId identifiant de l'événement
   */
  public void liberer(final String svixId) {
    Objects.requireNonNull(svixId, PARAM_ID);
    jdbc.update("DELETE FROM webhooks_resend_recus WHERE svix_id = :id", Map.of(PARAM_ID, svixId));
  }
}
