/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.maintenance;

import static org.junit.jupiter.api.Assertions.assertEquals;

import fr.strapontin.sources.ticketmaster.TicketmasterSource;
import fr.strapontin.worker.AbstractWorkerIntegrationTest;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Rétrogradation et révocation des sessions sur PostgreSQL.
 *
 * @since 3.2.7
 * @author Kwaite
 */
class WorkerRevocationServiceIntegrationTest extends AbstractWorkerIntegrationTest {

  @MockitoBean TicketmasterSource ticketmasterSource;

  @Autowired private NamedParameterJdbcTemplate jdbc;
  @Autowired private WorkerRevocationService service;

  @AfterEach
  void nettoyer() {
    jdbc.getJdbcTemplate().execute("DROP TRIGGER IF EXISTS refus_session ON spring_session");
    jdbc.getJdbcTemplate().execute("DROP FUNCTION IF EXISTS refuser_session()");
    jdbc.update("DELETE FROM spring_session", Map.of());
    jdbc.update("DELETE FROM users WHERE id = 'u-revoque'", Map.of());
  }

  @Test
  void executerRevoquerAdmins_sessionImpossibleASupprimer_roleInchange() {
    jdbc.update(
        "INSERT INTO users (id, username, email, role, revocation_admin_le) VALUES ('u-revoque',"
            + " 'u-revoque', 'r@test.fr', 'admin', now() - interval '1 hour')",
        Map.of());
    jdbc.update(
        "INSERT INTO spring_session (primary_id, session_id, creation_time, last_access_time,"
            + " max_inactive_interval, expiry_time, principal_name)"
            + " VALUES ('p1', 's1', 0, 0, 60, 0, 'u-revoque')",
        Map.of());
    jdbc.getJdbcTemplate()
        .execute(
            "CREATE FUNCTION refuser_session() RETURNS trigger LANGUAGE plpgsql AS"
                + " $$ BEGIN RAISE EXCEPTION 'refus'; END $$");
    jdbc.getJdbcTemplate()
        .execute(
            "CREATE TRIGGER refus_session BEFORE DELETE ON spring_session FOR EACH ROW"
                + " EXECUTE FUNCTION refuser_session()");

    service.executerRevoquerAdmins();

    assertEquals(
        "admin",
        jdbc.queryForObject(
            "SELECT role FROM users WHERE id = 'u-revoque'", Map.of(), String.class));
  }
}
