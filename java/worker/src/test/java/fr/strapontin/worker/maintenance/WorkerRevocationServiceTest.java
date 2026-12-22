/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.maintenance;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fr.strapontin.sources.SourceConcerts;
import fr.strapontin.sources.enrichissement.ResolveurNomCanonique;
import fr.strapontin.sources.ticketmaster.TicketmasterSource;
import fr.strapontin.worker.LogsAdminWorker;
import fr.strapontin.worker.fetch.DeriveVolumeFetchService;
import fr.strapontin.worker.sante.SuiviChroniciteService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Tests unitaires pour {@link WorkerRevocationService} (extrait de {@code WorkerService}).
 *
 * @since 2.2.6 (extrait dans sa forme actuelle en 2.7.0)
 * @author Kwaite
 */
class WorkerRevocationServiceTest {

  private NamedParameterJdbcTemplate jdbc;
  private WorkerRevocationService service;

  @BeforeEach
  void setUp() {
    jdbc = mock(NamedParameterJdbcTemplate.class);
    final TicketmasterSource tm = mock(TicketmasterSource.class);
    final ResolveurNomCanonique resolveur = mock(ResolveurNomCanonique.class);
    final LogsAdminWorker logsAdminWorker = new LogsAdminWorker(jdbc, new ObjectMapper());
    final WorkerStatsService workerStatsService =
        new WorkerStatsService(
            List.<SourceConcerts>of(),
            tm,
            resolveur,
            jdbc,
            logsAdminWorker,
            new io.micrometer.core.instrument.simple.SimpleMeterRegistry(),
            new SuiviChroniciteService(jdbc, new ObjectMapper()),
            new DeriveVolumeFetchService(jdbc, logsAdminWorker));
    service = new WorkerRevocationService(jdbc, workerStatsService);
  }

  @Test
  void executerRevoquerAdmins_aucunAdmin_nInsertePasLogs() {
    when(jdbc.queryForObject(anyString(), anyMap(), eq(Integer.class))).thenReturn(0);

    service.executerRevoquerAdmins();

    verify(jdbc, never()).update(contains("INSERT INTO logs_admin"), anyMap());
  }

  @Test
  void executerRevoquerAdmins_avecAdmins_insereLogs() {
    when(jdbc.queryForObject(anyString(), anyMap(), eq(Integer.class))).thenReturn(2);

    service.executerRevoquerAdmins();

    verify(jdbc).update(contains("INSERT INTO logs_admin"), anyMap());
  }
}
