/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.core;

import java.util.Map;
import java.util.Objects;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Règle unique de fusion des événements de deux salles ou artistes (web et
 * worker) : observations, plateau et matches suivent l'événement conservé.
 * @since 3.1.4
 * @author Kwaite
 */
public final class FusionEvenementsSql {

  /**
   * Fusion de deux salles : deux événements se rejoignent s'ils ont même
   * artiste, date, heure.
   */
  public static final Critere SALLE = new Critere("salle_id", "e1.artiste_norm = e2.artiste_norm");

  /**
   * Fusion de deux artistes : deux événements se rejoignent s'ils ont même
   * salle, date, heure.
   */
  public static final Critere ARTISTE = new Critere("artiste_id", "e1.salle_id = e2.salle_id");

  private FusionEvenementsSql() {}

  /**
   * Ce qui change entre une fusion de salles et une fusion d'artistes.
   *
   * @param colonne colonne de {@code evenements} qui désigne l'entité fusionnée
   * @param rapprochement condition d'identité de deux événements, hors date et
   *     heure
   */
  public record Critere(String colonne, String rapprochement) {}

  /**
   * @param jdbc accès JDBC (dans la transaction de la fusion)
   * @param critere salle ou artiste
   * @param ids paramètres {@code source} et {@code cible} (identifiants texte
   *     de l'entité)
   */
  public static void fusionner(
      final NamedParameterJdbcTemplate jdbc, final Critere critere, final Map<String, Object> ids) {
    Objects.requireNonNull(critere, "critere");
    Objects.requireNonNull(jdbc, "jdbc");
    final String appariement =
        "e1."
            + critere.colonne()
            + " = CAST(:source AS uuid) AND e2."
            + critere.colonne()
            + " = CAST(:cible AS uuid) AND "
            + critere.rapprochement()
            + " AND e1.date = e2.date AND e1.heure IS NOT DISTINCT FROM e2.heure";
    jdbc.update(
        "DELETE FROM observations o1 USING observations o2, evenements e1, evenements e2"
            + " WHERE o1.evenement_id = e1.id AND o2.evenement_id = e2.id AND "
            + appariement
            + " AND o1.source = o2.source AND o1.url IS NOT DISTINCT FROM o2.url",
        ids);
    // Plateau de l'événement absorbé reporté sur la cible, jamais laissé au
    // CASCADE.
    jdbc.update(
        "INSERT INTO evenement_artistes (evenement_id, artiste_norm, artiste_nom, artiste_id)"
            + " SELECT e2.id, ea.artiste_norm, ea.artiste_nom, ea.artiste_id"
            + " FROM evenement_artistes ea, evenements e1, evenements e2"
            + " WHERE ea.evenement_id = e1.id AND "
            + appariement
            + " ON CONFLICT DO NOTHING",
        ids);
    jdbc.update(
        "UPDATE observations SET evenement_id = e2.id FROM evenements e1, evenements e2"
            + " WHERE observations.evenement_id = e1.id AND "
            + appariement,
        ids);
    reporterCorrespondances(jdbc, appariement, ids);
    jdbc.update(
        "DELETE FROM evenements WHERE "
            + critere.colonne()
            + " = CAST(:source AS uuid) AND NOT EXISTS (SELECT 1 FROM observations"
            + " WHERE observations.evenement_id = evenements.id)",
        ids);
    jdbc.update(
        "UPDATE evenements SET "
            + critere.colonne()
            + " = CAST(:cible AS uuid) WHERE "
            + critere.colonne()
            + " = CAST(:source AS uuid)",
        ids);
  }

  /**
   * Décision de l'administrateur après fusion : une annulation suit la séance ;
   * une fiche écartée qui absorbe une fiche en vente redevient visible, sinon
   * la séance disparaîtrait avec son doublon.
   */
  private static void reporterDecision(
      final NamedParameterJdbcTemplate jdbc,
      final String appariement,
      final Map<String, Object> ids) {
    jdbc.update(
        "UPDATE evenements SET decision_admin = e1.decision_admin,"
            + " decision_admin_le = e1.decision_admin_le,"
            + " statut = e1.statut, annule_le = e1.annule_le"
            + " FROM evenements e1, evenements e2 WHERE evenements.id = e2.id AND "
            + appariement
            + " AND (e1.decision_admin = 'annulee' AND e2.decision_admin IS DISTINCT FROM 'annulee'"
            + " OR e1.decision_admin IS NULL AND e2.decision_admin = 'ecartee')",
        ids);
  }

  /**
   * Reporte les matches de {@code e1} sur {@code e2} (masqué, vu, notifié).
   * @param jdbc accès JDBC (dans la transaction de la fusion)
   * @param appariement condition SQL constante liant {@code e1} et {@code e2}
   * @param ids paramètres nommés de la condition
   */
  public static void reporterCorrespondances(
      final NamedParameterJdbcTemplate jdbc,
      final String appariement,
      final Map<String, Object> ids) {
    Objects.requireNonNull(jdbc, "jdbc");
    Objects.requireNonNull(appariement, "appariement");
    Objects.requireNonNull(ids, "ids");
    reporterDecision(jdbc, appariement, ids);
    jdbc.update(
        "INSERT INTO user_matches AS um (user_id, concert_id, notification_envoyee_le, masque_le,"
            + " statut_notifie, annonce_envoyee, vu_le, cree_le, canal_a_reprendre)"
            + " SELECT m.user_id, e2.id, min(m.notification_envoyee_le), min(m.masque_le),"
            + " max(m.statut_notifie), bool_or(m.annonce_envoyee), min(m.vu_le), min(m.cree_le),"
            + " max(m.canal_a_reprendre)"
            + " FROM user_matches m, evenements e1, evenements e2"
            + " WHERE m.concert_id = e1.id AND "
            + appariement
            + " GROUP BY m.user_id, e2.id"
            + " ON CONFLICT (user_id, concert_id) DO UPDATE SET"
            // Une annonce remise en attente (annoncée, sans date d'envoi) le reste.
            + " notification_envoyee_le = CASE WHEN"
            + " (um.notification_envoyee_le IS NULL AND um.annonce_envoyee) OR"
            + " (EXCLUDED.notification_envoyee_le IS NULL AND EXCLUDED.annonce_envoyee) THEN NULL"
            + " ELSE COALESCE(um.notification_envoyee_le, EXCLUDED.notification_envoyee_le) END,"
            + " masque_le = COALESCE(um.masque_le, EXCLUDED.masque_le),"
            + " statut_notifie = COALESCE(um.statut_notifie, EXCLUDED.statut_notifie),"
            + " annonce_envoyee = um.annonce_envoyee OR EXCLUDED.annonce_envoyee,"
            + " vu_le = COALESCE(um.vu_le, EXCLUDED.vu_le),"
            + " cree_le = LEAST(um.cree_le, EXCLUDED.cree_le),"
            + " canal_a_reprendre = COALESCE(um.canal_a_reprendre, EXCLUDED.canal_a_reprendre)",
        ids);
  }
}
