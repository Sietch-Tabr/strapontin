/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.utilisateur;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import fr.strapontin.web.AbstractWebIntegrationTest;
import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Changement d'identifiant et lecture de l'identifiant courant, sur les vraies
 * tables des comptes et de Spring Session.
 *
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
    jdbc.update("DELETE FROM users WHERE id = '33333333-3333-3333-3333-333333333333'", Map.of());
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
            + " VALUES (:id, :id, :maintenant, :maintenant, 2592000, :expiration, :compte)",
        Map.of(
            "id",
            id,
            "maintenant",
            System.currentTimeMillis(),
            "expiration",
            System.currentTimeMillis() + 2_592_000_000L,
            "compte",
            compte));
  }

  private int nombre(final String compte) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM SPRING_SESSION WHERE PRINCIPAL_NAME = :compte",
        Map.of("compte", compte),
        Integer.class);
  }

  @Test
  void majIdentifiant_compteAvecSessions_deplaceLesSessionsDuCompteEtLaisseLesAutres() {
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

  private String nomAffiche() {
    return jdbc.queryForObject(
        "SELECT display_username FROM users WHERE id = :id", Map.of("id", ID_ALICE), String.class);
  }

  @Test
  void majIdentifiant_nomAfficheNonPersonnalise_suitLeNouvelIdentifiant() {
    repository.majIdentifiant(ID_ALICE, "alice4");

    assertEquals("alice4", nomAffiche());
  }

  @Test
  void majIdentifiant_nomAffichePersonnalise_resteInchange() {
    jdbc.update(
        "UPDATE users SET display_username = 'Alice la Grande' WHERE id = :id",
        Map.of("id", ID_ALICE));

    repository.majIdentifiant(ID_ALICE, "alice5");

    assertEquals("Alice la Grande", nomAffiche());
    assertEquals("alice5", repository.lireIdentifiant(ID_ALICE));
  }

  @Test
  void majIdentifiant_identifiantDejaPris_laisseLeCompteEtSesSessionsInchanges() {
    jdbc.update(
        "INSERT INTO users (id, username, display_username, email, role)"
            + " VALUES ('33333333-3333-3333-3333-333333333333', 'pris', 'pris', 'pris@test.fr',"
            + " 'user')",
        Map.of());
    session("alice");

    assertThrows(DuplicateKeyException.class, () -> repository.majIdentifiant(ID_ALICE, "pris"));

    assertEquals("alice", repository.lireIdentifiant(ID_ALICE));
    assertEquals(1, nombre("alice"));
    assertEquals(0, nombre("pris"));
  }
}
