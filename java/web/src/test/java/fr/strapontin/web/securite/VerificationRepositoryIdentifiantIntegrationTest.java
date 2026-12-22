/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.strapontin.web.AbstractWebIntegrationTest;
import java.util.Map;
import java.util.Optional;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Lecture de l'identifiant d'un compte par son adresse, sur base réelle.
 *
 * @since 3.2.5
 * @author Kwaite
 */
class VerificationRepositoryIdentifiantIntegrationTest extends AbstractWebIntegrationTest {

  private static NamedParameterJdbcTemplate jdbc;
  private static VerificationRepository repository;

  @BeforeAll
  static void migrerBase() {
    final DriverManagerDataSource dataSource = new DriverManagerDataSource();
    dataSource.setDriverClassName("org.postgresql.Driver");
    dataSource.setUrl(postgres.getJdbcUrl());
    dataSource.setUsername(postgres.getUsername());
    dataSource.setPassword(postgres.getPassword());
    Flyway.configure().dataSource(dataSource).load().migrate();
    jdbc = new NamedParameterJdbcTemplate(dataSource);
    repository = new VerificationRepository(jdbc);
  }

  @BeforeEach
  void nettoyer() {
    jdbc.update("DELETE FROM users", Map.of());
  }

  @Test
  void identifiantPourEmail_compteConnu_retourneLIdentifiantMemeSiLAdresseEstEnCasseMixte() {
    jdbc.update(
        "INSERT INTO users (id, username, email) VALUES ('u1', 'alice.d', 'Alice@Test.fr')",
        Map.of());

    assertEquals(Optional.of("alice.d"), repository.identifiantPourEmail("alice@test.fr"));
  }

  @Test
  void identifiantPourEmail_deuxComptesDeCasseDifferente_retourneToujoursLeMemeOrdreAlphabetique() {
    jdbc.update(
        "INSERT INTO users (id, username, email) VALUES ('u2', 'zoe', 'Alice@Test.fr')", Map.of());
    jdbc.update(
        "INSERT INTO users (id, username, email) VALUES ('u3', 'alice.d', 'alice@test.fr')",
        Map.of());

    assertEquals(Optional.of("alice.d"), repository.identifiantPourEmail("alice@test.fr"));
  }

  @Test
  void identifiantPourEmail_adresseInconnue_retourneVide() {
    assertTrue(repository.identifiantPourEmail("inconnu@test.fr").isEmpty());
  }

  @Test
  void identifiantPourEmail_compteInviteSansIdentifiant_retourneVide() {
    jdbc.update("INSERT INTO users (id, email) VALUES ('u2', 'invite@test.fr')", Map.of());

    assertTrue(repository.identifiantPourEmail("invite@test.fr").isEmpty());
  }

  // Deux emplois simultanés d'un même lien : le second attend la fin du premier.
  @Test
  void lireIdentifiantParTokenHash_dansUneTransaction_verrouilleLeJeton() {
    repository.inserer(
        "v1", "reset:a@test.fr", "empreinte", java.time.Instant.now().plusSeconds(600));
    final var transactions =
        new org.springframework.jdbc.datasource.DataSourceTransactionManager(
            jdbc.getJdbcTemplate().getDataSource());
    final var premiere =
        new org.springframework.transaction.support.TransactionTemplate(transactions);

    premiere.executeWithoutResult(
        _ -> {
          repository.lireIdentifiantParTokenHash("empreinte");
          final var autre =
              new NamedParameterJdbcTemplate(
                  new DriverManagerDataSource(
                      postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()));
          org.junit.jupiter.api.Assertions.assertThrows(
              org.springframework.dao.DataAccessException.class,
              () ->
                  autre.queryForList(
                      "SELECT 1 FROM verifications WHERE value = 'empreinte' FOR UPDATE NOWAIT",
                      Map.of()));
        });
  }
}
