/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.maintenance;

import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fr.strapontin.worker.LogsAdminWorker;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Tests unitaires pour {@link DeriveDureeJob}, historiques du plus récent au plus ancien.
 *
 * @since 3.2.9
 * @author Kwaite
 */
class DeriveDureeJobTest {

  private static final String JOB = "fetch:artistes:batch";

  private NamedParameterJdbcTemplate jdbc;
  private LogsAdminWorker logsAdminWorker;
  private DeriveDureeJob derive;

  @BeforeEach
  void setUp() {
    jdbc = mock(NamedParameterJdbcTemplate.class);
    logsAdminWorker = mock(LogsAdminWorker.class);
    derive = new DeriveDureeJob(jdbc, logsAdminWorker);
  }

  private void verifier(final long dureeMs, final Long... historique) {
    when(jdbc.query(
            contains("fetch_jobs_historique"),
            anyMap(),
            org.mockito.ArgumentMatchers.<RowMapper<Long>>any()))
        .thenReturn(List.of(historique));
    derive.verifier(JOB, dureeMs, Instant.now());
  }

  private void assertSignale(final String motif) {
    verify(logsAdminWorker).inserer(eq("warn"), eq("derive-duree"), contains(motif), anyMap());
  }

  private void assertRienSignale() {
    verify(logsAdminWorker, never()).inserer(anyString(), anyString(), anyString(), anyMap());
  }

  @Test
  void verifier_historiqueInsuffisant_neSignalePas() {
    verifier(900_000, 40_000L, 40_000L, 40_000L, 40_000L);

    assertRienSignale();
  }

  @Test
  void verifier_cycleIsoleBienPlusLong_signale() {
    verifier(180_000, 34_500L, 34_700L, 48_200L, 24_200L, 24_100L);

    assertSignale("cycle bien plus long");
  }

  @Test
  void verifier_jobCourtQuiDouble_neSignalePas() {
    verifier(85_000, 40_000L, 39_000L, 41_000L, 40_500L, 38_000L);

    assertRienSignale();
  }

  // Un site de salle ajouté allongeait chaque cycle de 36 s : trop peu pour un cycle isolé.
  @Test
  void verifier_hausseModesteInstalleeDepuisCinqCycles_signale() {
    verifier(
        289_000, 288_000L, 290_000L, 287_000L, 289_000L, 254_000L, 252_000L, 256_000L, 253_000L,
        255_000L);

    assertSignale("durée en hausse");
  }

  @Test
  void verifier_quatreCyclesHautsSeulement_neSignalePasEncore() {
    verifier(
        289_000, 288_000L, 290_000L, 287_000L, 254_000L, 252_000L, 256_000L, 253_000L, 255_000L,
        254_000L);

    assertRienSignale();
  }

  @Test
  void verifier_dureesAlternantDeuxNiveaux_neSignalePas() {
    verifier(
        166_000, 115_000L, 165_000L, 123_000L, 113_000L, 113_000L, 117_000L, 160_000L, 158_000L,
        115_000L);

    assertRienSignale();
  }
}
