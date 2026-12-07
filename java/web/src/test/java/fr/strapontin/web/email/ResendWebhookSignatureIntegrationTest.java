/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.email;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fr.strapontin.web.AbstractWebIntegrationTest;
import fr.strapontin.web.admin.LogAdminService;
import fr.strapontin.web.config.ConfigService;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.ObjectMapper;

/**
 * Webhook Resend sur une instance configurée (secret présent), avec de
 * vraies signatures Svix et la vraie table de déduplication.
 * @since 3.2.3
 * @author Kwaite
 */
class ResendWebhookSignatureIntegrationTest extends AbstractWebIntegrationTest {

  private static final byte[] CLE =
      "cle-de-test-svix-0123456789abcdef".getBytes(StandardCharsets.UTF_8);
  private static final String SECRET = "whsec_" + Base64.getEncoder().encodeToString(CLE);
  private static final String CORPS =
      "{\"type\":\"email.bounced\",\"data\":{\"to\":[\"destinataire@test.fr\"]}}";

  private static NamedParameterJdbcTemplate jdbc;
  private EmailAlerteService alertes;
  private ResendWebhookController controller;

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

  @BeforeEach
  void preparer() {
    jdbc.update("DELETE FROM webhooks_resend_recus", Map.of());
    final ConfigService config = mock(ConfigService.class);
    when(config.lireConfig("RESEND_WEBHOOK_SECRET")).thenReturn(Optional.of(SECRET));
    alertes = mock(EmailAlerteService.class);
    when(alertes.envoyerNotificationBounce("destinataire@test.fr")).thenReturn(true);
    controller =
        new ResendWebhookController(
            config,
            alertes,
            new ObjectMapper(),
            mock(LogAdminService.class),
            new EvenementsWebhookRecus(jdbc));
  }

  private static String signer(final String id, final String horodatage, final String corps)
      throws Exception {
    final Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(CLE, "HmacSHA256"));
    final byte[] signature =
        mac.doFinal((id + "." + horodatage + "." + corps).getBytes(StandardCharsets.UTF_8));
    return "v1," + Base64.getEncoder().encodeToString(signature);
  }

  @Test
  void recevoirEvenement_signatureValide_estTraiteUneSeuleFoisMemeRejoue() throws Exception {
    final String horodatage = String.valueOf(Instant.now().getEpochSecond());
    final String signature = signer("msg_1", horodatage, CORPS);

    final var premiere = controller.recevoirEvenement("msg_1", horodatage, signature, CORPS);
    final var rejeu = controller.recevoirEvenement("msg_1", horodatage, signature, CORPS);

    assertEquals(HttpStatus.OK, premiere.getStatusCode());
    assertEquals(HttpStatus.OK, rejeu.getStatusCode());
    verify(alertes, times(1)).envoyerNotificationBounce("destinataire@test.fr");
  }

  @Test
  void recevoirEvenement_signatureForgee_retourne401SansTraitementNiMemorisation()
      throws Exception {
    final String horodatage = String.valueOf(Instant.now().getEpochSecond());
    final String forgee = signer("msg_2", horodatage, "{\"autre\":1}");

    final var reponse = controller.recevoirEvenement("msg_2", horodatage, forgee, CORPS);

    assertEquals(HttpStatus.UNAUTHORIZED, reponse.getStatusCode());
    verify(alertes, never()).envoyerNotificationBounce("destinataire@test.fr");
    assertEquals(
        0,
        jdbc.queryForObject("SELECT count(*) FROM webhooks_resend_recus", Map.of(), Integer.class));
  }

  @Test
  void recevoirEvenement_deuxEvenementsDistincts_sontTousDeuxTraites() throws Exception {
    final String horodatage = String.valueOf(Instant.now().getEpochSecond());

    controller.recevoirEvenement("msg_a", horodatage, signer("msg_a", horodatage, CORPS), CORPS);
    controller.recevoirEvenement("msg_b", horodatage, signer("msg_b", horodatage, CORPS), CORPS);

    verify(alertes, times(2)).envoyerNotificationBounce("destinataire@test.fr");
  }

  @Test
  void recevoirEvenement_envoiDeLAlerteEnEchec_n_enregistrePasLEvenementEtLeRejeuEstTraite()
      throws Exception {
    when(alertes.envoyerNotificationBounce("destinataire@test.fr")).thenReturn(false, true);
    final String horodatage = String.valueOf(Instant.now().getEpochSecond());
    final String signature = signer("msg_3", horodatage, CORPS);

    controller.recevoirEvenement("msg_3", horodatage, signature, CORPS);
    final int apresEchec =
        jdbc.queryForObject("SELECT count(*) FROM webhooks_resend_recus", Map.of(), Integer.class);
    controller.recevoirEvenement("msg_3", horodatage, signature, CORPS);
    controller.recevoirEvenement("msg_3", horodatage, signature, CORPS);

    assertEquals(0, apresEchec);
    verify(alertes, times(2)).envoyerNotificationBounce("destinataire@test.fr");
    assertEquals(
        1,
        jdbc.queryForObject("SELECT count(*) FROM webhooks_resend_recus", Map.of(), Integer.class));
  }
}
