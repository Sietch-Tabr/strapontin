/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.utilisateur;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.strapontin.web.AbstractWebIntegrationTest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Suppression d'un compte : le dernier administrateur est conservé, même quand
 * deux administrateurs se suppriment en même temps.
 * @since 3.2.4
 * @author Kwaite
 */
class UtilisateurRepositorySuppressionIntegrationTest extends AbstractWebIntegrationTest {

  private static final String ID_ADMIN_A = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
  private static final String ID_ADMIN_B = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";
  private static final String ID_SIMPLE = "cccccccc-cccc-cccc-cccc-cccccccccccc";

  private static NamedParameterJdbcTemplate jdbc;
  private static UtilisateurRepository repository;
  private static ExecutorService executeur;

  @BeforeAll
  static void migrerBase() {
    final DriverManagerDataSource dataSource = new DriverManagerDataSource();
    dataSource.setDriverClassName("org.postgresql.Driver");
    dataSource.setUrl(postgres.getJdbcUrl());
    dataSource.setUsername(postgres.getUsername());
    dataSource.setPassword(postgres.getPassword());
    Flyway.configure().dataSource(dataSource).load().migrate();
    jdbc = new NamedParameterJdbcTemplate(dataSource);
    repository = new UtilisateurRepository(jdbc, "secret-de-test-suppression", "");
    executeur = Executors.newSingleThreadExecutor();
  }

  @AfterAll
  static void arreter() {
    executeur.shutdownNow();
  }

  @BeforeEach
  void preparer() {
    jdbc.update("DELETE FROM users", Map.of());
    inserer(ID_ADMIN_A, "admina", "admin");
    inserer(ID_ADMIN_B, "adminb", "admin");
    inserer(ID_SIMPLE, "simple", "user");
  }

  private void inserer(final String id, final String identifiant, final String role) {
    jdbc.update(
        "INSERT INTO users (id, username, display_username, email, role)"
            + " VALUES (:id, :nom, :nom, :email, CAST(:role AS role_utilisateur))",
        Map.of("id", id, "nom", identifiant, "email", identifiant + "@test.fr", "role", role));
  }

  private boolean existe(final String id) {
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            "SELECT EXISTS (SELECT 1 FROM users WHERE id = :id)", Map.of("id", id), Boolean.class));
  }

  @Test
  void supprimerSaufDernierAdmin_utilisateurSimple_leSupprime() {
    assertTrue(repository.supprimerSaufDernierAdmin(ID_SIMPLE));

    assertFalse(existe(ID_SIMPLE));
  }

  @Test
  void supprimerSaufDernierAdmin_deuxAdmins_supprimeLePremierPuisRefuseLeDernier() {
    assertTrue(repository.supprimerSaufDernierAdmin(ID_ADMIN_A));
    assertFalse(repository.supprimerSaufDernierAdmin(ID_ADMIN_B));

    assertFalse(existe(ID_ADMIN_A));
    assertTrue(existe(ID_ADMIN_B));
  }

  @Test
  void supprimerSaufDernierAdmin_deuxSuppressionsSimultanees_enConserveUne() throws Exception {
    try (Connection premiere = postgres.createConnection("")) {
      premiere.setAutoCommit(false);
      // Première suppression ouverte, non validée : elle tient le verrou des admins.
      try (PreparedStatement verrou =
              premiere.prepareStatement("SELECT id FROM users WHERE role = 'admin' FOR UPDATE");
          PreparedStatement suppression =
              premiere.prepareStatement("DELETE FROM users WHERE id = ?")) {
        verrou.execute();
        suppression.setString(1, ID_ADMIN_A);
        suppression.executeUpdate();

        final Future<Boolean> seconde =
            executeur.submit(() -> repository.supprimerSaufDernierAdmin(ID_ADMIN_B));
        Thread.sleep(500);
        assertFalse(seconde.isDone(), "la seconde suppression doit attendre la première");

        premiere.commit();
        assertFalse(seconde.get(10, TimeUnit.SECONDS));
      }
    }

    assertFalse(existe(ID_ADMIN_A));
    assertTrue(existe(ID_ADMIN_B));
  }

  @Test
  void supprimerSaufDernierAdmin_autreAdminEnRevocationDifferee_refuseLaSuppression() {
    jdbc.update(
        "UPDATE users SET revocation_admin_le = now() + interval '1 day' WHERE id = :id",
        Map.of("id", ID_ADMIN_B));

    assertFalse(repository.supprimerSaufDernierAdmin(ID_ADMIN_A));

    assertTrue(existe(ID_ADMIN_A));
  }

  @Test
  void supprimerSaufDernierAdmin_adminEnRevocationDifferee_peutEtreSupprimeSiUnAutreRestera() {
    jdbc.update(
        "UPDATE users SET revocation_admin_le = now() + interval '1 day' WHERE id = :id",
        Map.of("id", ID_ADMIN_B));

    assertTrue(repository.supprimerSaufDernierAdmin(ID_ADMIN_B));

    assertTrue(existe(ID_ADMIN_A));
  }

  @Test
  void supprimerSaufDernierAdmin_deuxAppelsDuDepotEnMemeTemps_enConserventUnSeul()
      throws Exception {
    final ExecutorService deux = Executors.newFixedThreadPool(2);
    try {
      for (int tour = 0; tour < 25; tour++) {
        preparer();
        final CyclicBarrier depart = new CyclicBarrier(2);
        final Future<Boolean> a =
            deux.submit(
                () -> {
                  depart.await();
                  return repository.supprimerSaufDernierAdmin(ID_ADMIN_A);
                });
        final Future<Boolean> b =
            deux.submit(
                () -> {
                  depart.await();
                  return repository.supprimerSaufDernierAdmin(ID_ADMIN_B);
                });

        assertTrue(a.get(10, TimeUnit.SECONDS) ^ b.get(10, TimeUnit.SECONDS), "tour " + tour);
        assertTrue(existe(ID_ADMIN_A) ^ existe(ID_ADMIN_B), "tour " + tour);
      }
    } finally {
      deux.shutdownNow();
    }
  }

  @Test
  void deuxFacteursActif_compteInconnu_retourneFaux() {
    assertFalse(repository.deuxFacteursActif("dddddddd-dddd-dddd-dddd-dddddddddddd"));
  }
}
