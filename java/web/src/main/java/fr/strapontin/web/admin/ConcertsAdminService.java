/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import fr.strapontin.core.ProduitEventim;
import fr.strapontin.web.Pagination;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Revue manuelle des concerts flagués par la purge nocturne ({@code
 * suppression_suggeree_le}) — suppression définitive volontairement
 * manuelle, un concert réel peut être flagué à tort (doublon de salle
 * jamais fusionné, concert catalogué sous une autre attraction).
 * @since 2.8.3
 * @author Kwaite
 */
@Service
public class ConcertsAdminService {

  private static final int TAILLE_PAGE_DEFAUT = 50;

  // Situation : jumeau (même produit vivant), vu ailleurs depuis 7 jours, ou rien.
  private static final String SQL_LISTE =
      """
      SELECT c.id, c.artiste, c.salle, c.ville, c.date, c.heure, c.absences_consecutives,
             c.suppression_suggeree_le, COUNT(*) OVER() AS total_filtre,
             CASE
               WHEN EXISTS (
                 SELECT 1 FROM observations o
                 JOIN observations n ON n.source = 'eventim' AND n.evenement_id <> o.evenement_id
                   AND %1$s = %2$s
                 JOIN evenements v ON v.id = n.evenement_id
                 WHERE o.evenement_id = c.id AND o.source = 'eventim'
                   AND v.salle_id IS NOT DISTINCT FROM ev.salle_id
                   AND v.absences_consecutives = 0 AND v.suppression_suggeree_le IS NULL)
                 THEN 'jumeau'
               WHEN EXISTS (
                 SELECT 1 FROM observations o
                 WHERE o.evenement_id = c.id AND o.source <> 'eventim'
                   AND o.updated_at > now() - interval '7 days')
                 THEN 'annoncee_ailleurs'
               ELSE 'introuvable' END AS situation
      FROM concerts c JOIN evenements ev ON ev.id = c.id
      WHERE c.suppression_suggeree_le IS NOT NULL
      ORDER BY c.suppression_suggeree_le DESC, c.id
      LIMIT :taille OFFSET :offset
      """
          .formatted(ProduitEventim.expressionSql("o"), ProduitEventim.expressionSql("n"));

  private final NamedParameterJdbcTemplate jdbc;
  private final LogAdminService logAdminService;

  /**
   * @param jdbc accès JDBC
   * @param logAdminService journalisation des actions de revue
   */
  public ConcertsAdminService(
      final NamedParameterJdbcTemplate jdbc, final LogAdminService logAdminService) {
    this.jdbc = jdbc;
    this.logAdminService = logAdminService;
  }

  /**
   * Liste paginée des concerts flagués, du plus récemment flagué au plus
   * ancien.
   *
   * @param page numéro de page (0-indexé)
   * @return page de concerts en attente de revue
   */
  public ReponseConcertsAConfirmer lister(final int page) {
    final int pageNum = Pagination.numeroBorne(page);
    final Map<String, Object> paramsPage =
        Map.of("taille", TAILLE_PAGE_DEFAUT, "offset", pageNum * TAILLE_PAGE_DEFAUT);
    final long[] total = {0};
    final List<ConcertSuppressionSuggeree> concerts =
        jdbc.query(
            SQL_LISTE,
            paramsPage,
            (rs, _) -> {
              total[0] = rs.getLong("total_filtre");
              return new ConcertSuppressionSuggeree(
                  rs.getObject("id", UUID.class),
                  rs.getString("artiste"),
                  rs.getString("salle"),
                  rs.getString("ville"),
                  rs.getObject("date", LocalDate.class),
                  rs.getObject("heure", LocalTime.class),
                  rs.getInt("absences_consecutives"),
                  rs.getTimestamp("suppression_suggeree_le").toInstant(),
                  rs.getString("situation"));
            });

    // Page vide (offset au-delà du total) : aucune ligne ne porte total_filtre,
    // d'où un second aller-retour pour le total réel.
    if (concerts.isEmpty() && pageNum > 0) {
      final Long totalVide =
          jdbc.queryForObject(
              "SELECT COUNT(*) FROM concerts WHERE suppression_suggeree_le IS NOT NULL",
              Map.of(),
              Long.class);
      total[0] = totalVide != null ? totalVide : 0;
    }

    final int totalPages = Math.max(1, (int) Math.ceil((double) total[0] / TAILLE_PAGE_DEFAUT));
    return new ReponseConcertsAConfirmer(concerts, pageNum, totalPages, total[0]);
  }

  /**
   * Supprime définitivement un concert flagué.
   *
   * @param id UUID du concert
   * @return {@code true} si un concert flagué correspondant a été supprimé
   */
  public boolean confirmerSuppression(final UUID id) {
    Objects.requireNonNull(id, "id");
    final int lignes =
        jdbc.update(
            "DELETE FROM evenements WHERE id = CAST(:id AS uuid) AND suppression_suggeree_le IS NOT"
                + " NULL",
            Map.of("id", id.toString()));
    if (lignes > 0) {
      logAdminService.logAdmin(
          "info",
          "admin",
          "concert flagué supprimé définitivement",
          Map.of("concertId", id.toString()));
    }
    return lignes > 0;
  }

  /**
   * Annule le flag de suppression d'un concert (faux positif) et le déclare
   * maintenu : remis à zéro, il n'est plus jamais signalé à supprimer.
   *
   * @param id UUID du concert
   * @return {@code true} si un concert flagué correspondant a été restauré
   */
  public boolean annulerSuppression(final UUID id) {
    Objects.requireNonNull(id, "id");
    final int lignes =
        jdbc.update(
            """
            UPDATE evenements
            SET suppression_suggeree_le = NULL, absences_consecutives = 0, absence_detectee_le = NULL,
                maintenu_le = now()
            WHERE id = CAST(:id AS uuid) AND suppression_suggeree_le IS NOT NULL
            """,
            Map.of("id", id.toString()));
    if (lignes > 0) {
      logAdminService.logAdmin(
          "info", "admin", "flag de suppression annulé", Map.of("concertId", id.toString()));
    }
    return lignes > 0;
  }
}
