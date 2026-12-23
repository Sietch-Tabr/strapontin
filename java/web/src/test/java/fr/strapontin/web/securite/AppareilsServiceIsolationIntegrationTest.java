package fr.strapontin.web.securite;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.strapontin.web.AbstractWebIntegrationTest;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * La révocation d'un appareil ne touche que les sessions de son propriétaire.
 *
 * @since 3.2.7
 * @author Kwaite
 */
class AppareilsServiceIsolationIntegrationTest extends AbstractWebIntegrationTest {

  private static NamedParameterJdbcTemplate jdbc;

  @BeforeAll
  static void migrerBase() {
    final DriverManagerDataSource source = new DriverManagerDataSource();
    source.setDriverClassName("org.postgresql.Driver");
    source.setUrl(postgres.getJdbcUrl());
    source.setUsername(postgres.getUsername());
    source.setPassword(postgres.getPassword());
    Flyway.configure().dataSource(source).load().migrate();
    jdbc = new NamedParameterJdbcTemplate(source);
  }

  @BeforeEach
  void preparer() {
    jdbc.update("DELETE FROM spring_session", Map.of());
    jdbc.update("INSERT INTO users (id, email) VALUES ('proprio', 'p@test.fr')", Map.of());
    jdbc.update(
        "INSERT INTO spring_session (primary_id, session_id, creation_time, last_access_time,"
            + " max_inactive_interval, expiry_time, principal_name)"
            + " VALUES ('p1', 's1', 0, 0, 60, 60, 'proprio')",
        Map.of());
    jdbc.update(
        "INSERT INTO session_appareils (session_id, user_id) VALUES ('s1', 'proprio')", Map.of());
  }

  private String appareil() {
    return jdbc.queryForObject(
        "SELECT CAST(appareil_id AS text) FROM session_appareils", Map.of(), String.class);
  }

  private int sessions() {
    return jdbc.queryForObject("SELECT count(*) FROM spring_session", Map.of(), Integer.class);
  }

  @Test
  void revoquerAppareil_appareilDUnAutreCompte_neFaitRien() {
    assertFalse(new AppareilsService(jdbc).revoquerAppareil("intrus", appareil()));

    assertEquals(1, sessions());
  }

  @Test
  void revoquerAppareil_sonAppareil_fermeLaSession() {
    assertTrue(new AppareilsService(jdbc).revoquerAppareil("proprio", appareil()));

    assertEquals(0, sessions());
  }
}
