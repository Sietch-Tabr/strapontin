/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.maintenance;

import static org.junit.jupiter.api.Assertions.assertEquals;

import fr.strapontin.sources.ticketmaster.TicketmasterSource;
import fr.strapontin.worker.AbstractWorkerIntegrationTest;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Purge des salles face à un suivi posé au même moment, et clé des événements sans salle.
 *
 * @since 3.2.7
 * @author Kwaite
 */
class WorkerPurgeSallesConcurrenceIntegrationTest extends AbstractWorkerIntegrationTest {

  @MockitoBean TicketmasterSource ticketmasterSource;

  @Autowired private WorkerPurgeService service;
  @Autowired private NamedParameterJdbcTemplate jdbc;
  @Autowired private TransactionOperations transaction;

  @Test
  void executerPurgerSalles_suiviEnCoursDEcriture_gardeLaSalle() throws Exception {
    jdbc.update("DELETE FROM users WHERE id = 'u-purge'", Map.of());
    jdbc.update("INSERT INTO users (id, email) VALUES ('u-purge', 'purge@test.fr')", Map.of());
    final UUID salle =
        jdbc.queryForObject(
            "INSERT INTO salles (salle_cle, nom, nom_norm)"
                + " VALUES ('salle-purge', 'Salle', 'salle') RETURNING id",
            Map.of(),
            UUID.class);
    final CountDownLatch suivi = new CountDownLatch(1);
    final CountDownLatch valider = new CountDownLatch(1);

    try (var fils = Executors.newFixedThreadPool(2)) {
      final var abonnement =
          fils.submit(() ->
              transaction.executeWithoutResult(_ -> {
                jdbc.update(
                    "INSERT INTO user_salles (user_id, salle_id)" + " VALUES ('u-purge', :salle)",
                    Map.of("salle", salle));
                suivi.countDown();
                attendre(valider);
              }));
      attendre(suivi);
      final var purge = fils.submit(service::executerPurgerSalles);
      Thread.sleep(1000);
      valider.countDown();
      abonnement.get();
      purge.get();
    }

    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT count(*) FROM user_salles WHERE user_id = 'u-purge'", Map.of(), Integer.class));
  }

  @Test
  void evenements_sansSalle_deuxVillesSontDistinctes() {
    jdbc.update("DELETE FROM evenements WHERE artiste_norm = 'sans salle'", Map.of());
    for (final String ville : new String[] {"Lille", "Nice"}) {
      jdbc.update(
          "INSERT INTO evenements (artiste_norm, date, salle_norm, ville)"
              + " VALUES ('sans salle', CURRENT_DATE + 30, 'x', :ville)",
          Map.of("ville", ville));
    }

    assertEquals(
        2,
        jdbc.queryForObject(
            "SELECT count(*) FROM evenements WHERE artiste_norm = 'sans salle'",
            Map.of(),
            Integer.class));
  }

  private static void attendre(final CountDownLatch signal) {
    try {
      if (!signal.await(10, TimeUnit.SECONDS)) {
        throw new IllegalStateException("signal jamais reçu");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }
}
