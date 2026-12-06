/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.notification;

import fr.strapontin.worker.maintenance.WorkerPurgeService;

/**
 * Statut d'une séance tel que l'annonce l'exprime : celui de la billetterie,
 * sauf une séance que plus aucune source ne renvoie depuis le seuil de purge et
 * que l'administrateur n'a pas maintenue, dite annulée sans certitude.
 *
 * @since 3.2.3
 * @author Kwaite
 */
final class StatutNotification {

  /** Séance annulée par sa billetterie. */
  /* package-private : utilisé par les notifications (même package). */
  static final String ANNULE = "cancelled";

  /** Séance disparue des billetteries, annulation non confirmée. */
  /* package-private : utilisé par les notifications (même package). */
  static final String ANNULE_INCERTAIN = "cancelled_incertain";

  /**
   * Expression SQL du statut annoncé, pour un alias {@code c} de la vue {@code
   * concerts} et un alias {@code ev} de {@code evenements}.
   */
  /* package-private : utilisé par les requêtes de notification (même package). */
  static final String SQL_STATUT_ANNONCE =
      "CASE WHEN c.statut = 'cancelled' THEN 'cancelled'"
          + " WHEN ev.absences_consecutives >= "
          + WorkerPurgeService.SEUIL_PURGE_ABSENCES
          + " AND ev.suppression_suggeree_le IS NOT NULL AND ev.maintenu_le IS NULL"
          + " THEN 'cancelled_incertain' ELSE c.statut END";

  private StatutNotification() {}

  /**
   * @param statut statut annoncé, peut être {@code null}
   * @return {@code true} si c'est une annulation, certaine ou non
   */
  /* package-private : utilisé par les notifications (même package). */
  static boolean estAnnulation(final String statut) {
    return ANNULE.equals(statut) || ANNULE_INCERTAIN.equals(statut);
  }
}
