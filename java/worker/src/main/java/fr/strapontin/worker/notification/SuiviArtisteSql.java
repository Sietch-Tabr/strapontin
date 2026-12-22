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

  /**
   * Suffixe « (avec …) » nommant au plus trois artistes suivis du plateau
   * quand l'artiste affiché ne l'est pas, vide sinon ; mêmes alias.
   */
  /* package-private : utilisé par les requêtes de notification (même package). */
  static final String AVEC_ARTISTES_DU_PLATEAU =
      "COALESCE((SELECT ' (avec ' || string_agg(s.nom, ', ' ORDER BY s.nom)"
          + " FILTER (WHERE s.rang <= 3) || CASE WHEN count(*) > 3 THEN '…' ELSE '' END || ')'"
          + " FROM (SELECT af.nom, row_number() OVER (ORDER BY af.nom) AS rang"
          + " FROM evenement_artistes ea"
          + " JOIN user_artistes ua ON ua.artiste_id = ea.artiste_id AND ua.user_id = um.user_id"
          + " JOIN artistes af ON af.id = ea.artiste_id"
          + " WHERE ea.evenement_id = c.id AND af.nom_norm <> c.artiste_norm"
          + " AND NOT EXISTS (SELECT 1 FROM user_artistes p"
          + " WHERE p.user_id = um.user_id AND p.artiste_id = c.artiste_id)) s), '')";

  private SuiviArtisteSql() {}
}
