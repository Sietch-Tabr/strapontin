/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.utilisateur;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import fr.strapontin.web.AbstractWebIntegrationTest;
import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Changement d'identifiant et lecture de l'identifiant courant, sur les vraies
 * tables des comptes et de Spring Session.
 * @since 3.2.4
 * @author Kwaite
 */
class UtilisateurRepositoryIdentifiantIntegrationTest extends AbstractWebIntegrationTest {

  private static final String ID_ALICE = "11111111-1111-1111-1111-111111111111";

  private static NamedParameterJdbcTemplate jdbc;
  private static UtilisateurRepository repository;

  @BeforeAll
  static void migrerBase() {
    final DriverManagerDataSource dataSource = new DriverManagerDataSource();
    dataSource.setDriverClassName("org.postgresql.Driver");
    dataSource.setUrl(postgres.getJdbcUrl());
    dataSource.setUsername(postgres.getUsername());
    dataSource.setPassword(postgres.getPassword());
    Flyway.configure().dataSource(dataSource).load().migrate();
    jdbc = new NamedParameterJdbcTemplate(dataSource);
    repository = new UtilisateurRepository(jdbc, "secret-de-test-identifiant", "");
  }

  @BeforeEach
  void preparer() {
    jdbc.update("DELETE FROM SPRING_SESSION", Map.of());
    jdbc.update("DELETE FROM users WHERE id = :id", Map.of("id", ID_ALICE));
    jdbc.update(
        "INSERT INTO users (id, username, display_username, email, role)"
            + " VALUES (:id, 'alice', 'alice', 'alice@test.fr', 'user')",
        Map.of("id", ID_ALICE));
  }

  private void session(final String compte) {
    final String id = UUID.randomUUID().toString();
    jdbc.update(
        "INSERT INTO SPRING_SESSION (PRIMARY_ID, SESSION_ID, CREATION_TIME, LAST_ACCESS_TIME,"
            + " MAX_INACTIVE_INTERVAL, EXPIRY_TIME, PRINCIPAL_NAME)"
            + " VALUES (:id, :id, 1000, 1000, 2592000, 2592001000, :compte)",
        Map.of("id", id, "compte", compte));
  }

  private int nombre(final String compte) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM SPRING_SESSION WHERE PRINCIPAL_NAME = :compte",
        Map.of("compte", compte),
        Integer.class);
  }

  @Test
  void majIdentifiant_deplaceLesSessionsDuCompteEtLaisseLesAutres() {
    session("alice");
    session("alice");
    session("bob");

    repository.majIdentifiant(ID_ALICE, "alice2");

    assertEquals("alice2", repository.lireIdentifiant(ID_ALICE));
    assertEquals(0, nombre("alice"));
    assertEquals(2, nombre("alice2"));
    assertEquals(1, nombre("bob"));
  }

  @Test
  void majIdentifiant_sansSession_changeLIdentifiantSansErreur() {
    repository.majIdentifiant(ID_ALICE, "alice3");

    assertEquals("alice3", repository.lireIdentifiant(ID_ALICE));
  }

  @Test
  void lireIdentifiant_compteInconnu_retourneNull() {
    assertNull(repository.lireIdentifiant("22222222-2222-2222-2222-222222222222"));
  }
}
