/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Tests unitaires pour {@link JobsAdminService} (extrait de {@code AdminService}).
 *
 * @since 2.1.0 (extrait dans sa forme actuelle en 2.7.0)
 * @author Kwaite
 */
class JobsAdminServiceTest {

  @Test
  void completerAvecJobsJamaisExecutes_jobPlanifieSansHistorique_ajouteEntreeSynthetique() {
    final List<StatJob> statsConnus =
        List.of(new StatJob("purger:concerts", Instant.EPOCH, 10, 1, 2, null, null));
    final Map<String, Instant> prochainesExec =
        Map.of(
            "purger:concerts", Instant.EPOCH,
            "reconciliation:nocturne", Instant.MAX);

    final List<StatJob> resultat =
        JobsAdminService.completerAvecJobsJamaisExecutes(statsConnus, prochainesExec);

    assertEquals(2, resultat.size());
    final StatJob jamaisExecute =
        resultat.stream()
            .filter(s -> s.typeJob().equals("reconciliation:nocturne"))
            .findFirst()
            .orElseThrow();
    assertNull(jamaisExecute.derniereExec());
    assertEquals(Instant.MAX, jamaisExecute.prochaineExec());
  }

  @Test
  void completerAvecJobsJamaisExecutes_tousLesJobsConnus_neDupliquePas() {
    final List<StatJob> statsConnus =
        List.of(new StatJob("purger:concerts", Instant.EPOCH, 10, 1, 2, null, null));
    final Map<String, Instant> prochainesExec = Map.of("purger:concerts", Instant.EPOCH);

    final List<StatJob> resultat =
        JobsAdminService.completerAvecJobsJamaisExecutes(statsConnus, prochainesExec);

    assertEquals(1, resultat.size());
  }
}
