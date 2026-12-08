/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.sante;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import fr.strapontin.sources.ticketmaster.TicketmasterSource;
import fr.strapontin.worker.AbstractWorkerIntegrationTest;
import fr.strapontin.worker.maintenance.WorkerStatsService;
import fr.strapontin.worker.quota.GestionQuotaTM;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.contributor.Health;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Lecture réelle de {@code fetch_jobs} par {@link SourcesHealthIndicator} : un cycle suspendu
 * faute de quota n'est pas une source en erreur, une vraie erreur l'est.
 *
 * @since 3.2.4
 * @author Kwaite
 */
class SourcesHealthIndicatorIntegrationTest extends AbstractWorkerIntegrationTest {

  @MockitoBean TicketmasterSource ticketmasterSource;

  @Autowired private NamedParameterJdbcTemplate jdbc;

  private SourcesHealthIndicator indicateur;

  @BeforeEach
  void preparer() {
    jdbc.update("DELETE FROM fetch_jobs", Map.of());
    final GestionQuotaTM quota = mock(GestionQuotaTM.class);
    when(quota.lireQuota()).thenReturn(Optional.empty());
    indicateur = new SourcesHealthIndicator(quota, jdbc);
  }

  private void jobEnErreur(final String typeJob, final String erreur) {
    jdbc.update(
        "INSERT INTO fetch_jobs (type_job, derniere_exec, erreur) VALUES (:type, now(), :erreur)",
        Map.of("type", typeJob, "erreur", erreur));
  }

  @Test
  void health_cycleSuspenduPourQuota_nEstPasUneSourceEnErreur() {
    jobEnErreur("fetch:region", WorkerStatsService.ResultatJob.MOTIF_QUOTA_INSUFFISANT);

    final Health sante = indicateur.health();

    assertFalse(sante.getDetails().containsKey("sourcesEnErreur"));
  }

  @Test
  void health_jobEnErreurReelle_estSignaleAvecSonMessage() {
    jobEnErreur("fetch:region", "Worker inaccessible");
    jobEnErreur("fetch:salles:all", WorkerStatsService.ResultatJob.MOTIF_QUOTA_INSUFFISANT);

    final Health sante = indicateur.health();

    @SuppressWarnings("unchecked")
    final Map<String, Object> enErreur =
        (Map<String, Object>) sante.getDetails().get("sourcesEnErreur");
    assertEquals(Map.of("fetch:region", "Worker inaccessible"), enErreur);
  }
}
