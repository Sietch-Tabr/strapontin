/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
 * Suppression et plafond des sessions d'un compte, sur la vraie table de
 * Spring Session.
 *
 * @since 3.2.3
 * @author Kwaite
 */
class SessionsCompteIntegrationTest extends AbstractWebIntegrationTest {

  private static NamedParameterJdbcTemplate jdbc;
  private static SessionsCompte sessions;

  @BeforeAll
  static void migrerBase() {
    final DriverManagerDataSource dataSource = new DriverManagerDataSource();
    dataSource.setDriverClassName("org.postgresql.Driver");
    dataSource.setUrl(postgres.getJdbcUrl());
    dataSource.setUsername(postgres.getUsername());
    dataSource.setPassword(postgres.getPassword());
    Flyway.configure().dataSource(dataSource).load().migrate();
    jdbc = new NamedParameterJdbcTemplate(dataSource);
    sessions = new SessionsCompte(jdbc);
  }

  @BeforeEach
  void vider() {
    jdbc.update("DELETE FROM SPRING_SESSION", Map.of());
  }

  private void session(final String compte, final long creation) {
    final String id = UUID.randomUUID().toString();
    jdbc.update(
        "INSERT INTO SPRING_SESSION (PRIMARY_ID, SESSION_ID, CREATION_TIME, LAST_ACCESS_TIME,"
            + " MAX_INACTIVE_INTERVAL, EXPIRY_TIME, PRINCIPAL_NAME)"
            + " VALUES (:id, :id, :creation, :creation, 2592000, :expiration, :compte)",
        Map.of(
            "id",
            id,
            "creation",
            creation,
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
  void supprimerToutes_deuxComptesAvecSessions_neToucheQueLeCompteVise() {
    session("alice", 1000);
    session("alice", 2000);
    session("bob", 3000);

    sessions.supprimerToutes("alice");

    assertEquals(0, nombre("alice"));
    assertEquals(1, nombre("bob"));
  }

  @Test
  void limiter_plafondAtteint_laisseUnePlaceALaSessionEnCoursDOuverture() {
    final int total = SessionsCompte.MAX_SESSIONS + 3;
    for (int i = 1; i <= total; i++) {
      session("alice", i * 1000L);
    }
    session("bob", 500);

    sessions.limiter("alice");

    assertEquals(SessionsCompte.MAX_SESSIONS - 1, nombre("alice"));
    assertEquals(
        (total - (SessionsCompte.MAX_SESSIONS - 1) + 1) * 1000L,
        jdbc.queryForObject(
            "SELECT min(CREATION_TIME) FROM SPRING_SESSION WHERE PRINCIPAL_NAME = 'alice'",
            Map.of(),
            Long.class));
    assertEquals(1, nombre("bob"));
  }

  @Test
  void limiter_sessionsEnAttenteDeSecondFacteur_neComptentPasEtRestent() {
    for (int i = 1; i <= SessionsCompte.MAX_SESSIONS - 1; i++) {
      session("alice", i * 1000L);
    }
    session("alice", 50_000L);
    jdbc.update(
        "INSERT INTO SPRING_SESSION_ATTRIBUTES (SESSION_PRIMARY_ID, ATTRIBUTE_NAME,"
            + " ATTRIBUTE_BYTES) SELECT PRIMARY_ID, 'TOTP_EN_ATTENTE', '' FROM SPRING_SESSION"
            + " WHERE CREATION_TIME = 50000",
        Map.of());

    sessions.limiter("alice");

    assertEquals(SessionsCompte.MAX_SESSIONS, nombre("alice"));
  }
}
