/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.notification;

/**
 * Fragment SQL « le compte suit l'artiste du concert » (artiste principal ou
 * plateau), partagé par le chargement des matches du digest et la remise au
 * digest d'un match dont la séance a changé de statut.
 *
 * @since 3.2.3
 * @author Kwaite
 */
final class SuiviArtisteSql {

  /**
   * Condition à placer dans une clause {@code WHERE} ; alias attendus : {@code um}
   * ({@code user_matches}) et {@code c} ({@code concerts}).
   */
  /* package-private : utilisé par les requêtes de notification (même package). */
  static final String SUIT_L_ARTISTE =
      "EXISTS (SELECT 1 FROM user_artistes ua WHERE ua.user_id = um.user_id"
          + " AND (c.artiste_id = ua.artiste_id OR EXISTS (SELECT 1 FROM evenement_artistes ea"
          + " WHERE ea.evenement_id = c.id AND ea.artiste_id = ua.artiste_id)))";

  private SuiviArtisteSql() {}
}
