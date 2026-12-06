/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import fr.strapontin.web.AbstractWebIntegrationTest;
import fr.strapontin.web.admin.LogAdminService;
import fr.strapontin.web.utilisateur.UserController;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Le compteur d'échecs TOTP sur la vraie base : des tentatives simultanées ne
 * dépassent jamais le seuil.
 * @since 3.2.3
 * @author Kwaite
 */
class TotpChallengeServiceIntegrationTest extends AbstractWebIntegrationTest {

  private static NamedParameterJdbcTemplate jdbc;

  @BeforeAll
  static void migrerBase() {
    final DriverManagerDataSource dataSource = new DriverManagerDataSource();
    dataSource.setDriverClassName("org.postgresql.Driver");
    dataSource.setUrl(postgres.getJdbcUrl());
    dataSource.setUsername(postgres.getUsername());
    dataSource.setPassword(postgres.getPassword());
    Flyway.configure().dataSource(dataSource).load().migrate();
    jdbc = new NamedParameterJdbcTemplate(dataSource);
  }

  @Test
  void verifier_vingtCodesFauxSimultanes_neVerifieQueCinqCodes() {
    jdbc.update(
        "INSERT INTO users (id, email, role, display_username) VALUES"
            + " ('totp-simultane', 'totp-simultane@test.fr', 'user', 'totp')",
        Map.of());
    final UserController userController = mock(UserController.class);
    when(userController.lireSecretTotp("totp-simultane")).thenReturn("SECRET");
    final TotpService totpService = mock(TotpService.class);
    when(totpService.verifierCode(anyString(), anyString())).thenReturn(false);
    final TotpChallengeService service =
        new TotpChallengeService(jdbc, userController, totpService, mock(LogAdminService.class));

    final List<CompletableFuture<ResultatTotp>> appels = new ArrayList<>();
    for (int i = 0; i < 20; i++) {
      appels.add(
          CompletableFuture.supplyAsync(
              () ->
                  service.verifier(
                      new TotpChallengeService.ChallengeTotp(
                          "totp-simultane", "totp", "000000", "127.0.0.1"))));
    }
    final long verifies =
        appels.stream()
            .map(CompletableFuture::join)
            .filter(r -> r.statut() != ResultatTotp.Statut.DEJA_VERROUILLE)
            .count();

    assertEquals(5, verifies);
    assertEquals(
        5,
        jdbc.queryForObject(
            "SELECT totp_failure_count FROM users WHERE id = 'totp-simultane'",
            Map.of(),
            Integer.class));
  }
}
