/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.maintenance;

import fr.strapontin.worker.LogsAdminWorker;
import fr.strapontin.worker.fetch.DeriveVolumeFetchService;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Signale un job réussi dont la durée s'allonge anormalement par rapport à son
 * historique : un cycle isolé bien plus long que d'habitude, ou plusieurs cycles
 * de suite au-dessus du niveau habituel (hausse modeste mais installée).
 * @since 3.2.9
 * @author Kwaite
 */
final class DeriveDureeJob {

  private static final Logger LOG = LoggerFactory.getLogger(DeriveDureeJob.class);

  private static final int NB_CYCLES_REFERENCE_MIN = 5;
  // Cycle courant compris : une matinée de réseau lent ne suffit pas.
  private static final int NB_CYCLES_HAUSSE_DURABLE = 5;
  private static final double FACTEUR_CYCLE_ISOLE = 1.5;
  private static final long ECART_CYCLE_ISOLE_MS = 60_000;
  private static final double FACTEUR_HAUSSE_DURABLE = 1.1;
  private static final long ECART_HAUSSE_DURABLE_MS = 20_000;
  private static final double RANG_MEDIANE = 0.5;
  private static final double RANG_NIVEAU_HAUT = 0.9;
  private static final int LIMITE_HISTORIQUE = 400;

  private final NamedParameterJdbcTemplate jdbc;
  private final LogsAdminWorker logsAdminWorker;

  /* package-private : instancié par WorkerStatsService (même package). */
  DeriveDureeJob(final NamedParameterJdbcTemplate jdbc, final LogsAdminWorker logsAdminWorker) {
    this.jdbc = jdbc;
    this.logsAdminWorker = logsAdminWorker;
  }

  /**
   * @param typeJob type de job (ex. "fetch:artistes:batch")
   * @param dureeMs durée du cycle qui vient de réussir
   * @param avant horodatage du cycle courant (exclu de l'historique)
   */
  /* package-private : appelé par WorkerStatsService (même package). */
  void verifier(final String typeJob, final long dureeMs, final Instant avant) {
    final List<Long> historique = lireDurees(typeJob, avant);
    if (historique.size() < NB_CYCLES_REFERENCE_MIN) {
      return;
    }
    final long mediane = quantile(historique, RANG_MEDIANE);
    if (depasse(dureeMs, mediane, FACTEUR_CYCLE_ISOLE, ECART_CYCLE_ISOLE_MS)) {
      signaler("cycle bien plus long que d'habitude", typeJob, dureeMs, mediane);
      return;
    }
    verifierHausseDurable(typeJob, dureeMs, historique);
  }

  private void verifierHausseDurable(
      final String typeJob, final long dureeMs, final List<Long> historique) {
    final int nbRecents = NB_CYCLES_HAUSSE_DURABLE - 1;
    final List<Long> anterieurs = historique.subList(nbRecents, historique.size());
    if (anterieurs.size() < NB_CYCLES_REFERENCE_MIN) {
      return;
    }
    final long plusCourt =
        Math.min(
            dureeMs,
            historique.subList(0, nbRecents).stream().mapToLong(Long::longValue).min().orElse(0));
    final long mediane = quantile(anterieurs, RANG_MEDIANE);
    if (plusCourt > quantile(anterieurs, RANG_NIVEAU_HAUT)
        && depasse(plusCourt, mediane, FACTEUR_HAUSSE_DURABLE, ECART_HAUSSE_DURABLE_MS)) {
      signaler("durée en hausse depuis plusieurs cycles", typeJob, dureeMs, mediane);
    }
  }

  // Écart absolu exigé aussi : un job de quelques millisecondes double sans raison.
  private static boolean depasse(
      final long dureeMs, final long reference, final double facteur, final long ecartMs) {
    return dureeMs > reference * facteur && dureeMs - reference >= ecartMs;
  }

  private void signaler(
      final String motif, final String typeJob, final long dureeMs, final long mediane) {
    LOG.warn("derive:duree typeJob={} dureeMs={} medianeMs={}", typeJob, dureeMs, mediane);
    // Message sans mesure : un même avertissement n'est écrit qu'une fois par jour.
    logsAdminWorker.inserer(
        "warn",
        "derive-duree",
        motif + " typeJob=" + typeJob,
        Map.of("typeJob", typeJob, "dureeMs", dureeMs, "medianeRecenteMs", mediane));
  }

  private static long quantile(final List<Long> durees, final double rang) {
    final List<Long> triees = durees.stream().sorted().toList();
    return triees.get((int) Math.ceil(rang * triees.size()) - 1);
  }

  private List<Long> lireDurees(final String typeJob, final Instant avant) {
    return jdbc.query(
        """
        SELECT duree_ms FROM fetch_jobs_historique
        WHERE type_job = :typeJob AND erreur IS NULL AND NOT retry_cible
          AND duree_ms IS NOT NULL AND exec_le < :avant AND exec_le >= :debut
        ORDER BY exec_le DESC
        LIMIT :limite
        """,
        Map.of(
            "typeJob",
            typeJob,
            "avant",
            avant.atOffset(ZoneOffset.UTC),
            "debut",
            avant
                .minus(DeriveVolumeFetchService.JOURS_HISTORIQUE, ChronoUnit.DAYS)
                .atOffset(ZoneOffset.UTC),
            "limite",
            LIMITE_HISTORIQUE),
        (rs, _) -> rs.getLong("duree_ms"));
  }
}
