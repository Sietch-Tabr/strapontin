/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.email;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
  private LogAdminService journal;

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
    journal = mock(LogAdminService.class);
    when(alertes.envoyerNotificationBounce("destinataire@test.fr")).thenReturn(true);
    controller =
        new ResendWebhookController(
            config, alertes, new ObjectMapper(), journal, new EvenementsWebhookRecus(jdbc));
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
  void recevoirEvenement_alerteEnEchec_resteRejouableSansRepeterLaTrace() throws Exception {
    when(alertes.envoyerNotificationBounce("destinataire@test.fr")).thenReturn(false, true);
    final String horodatage = String.valueOf(Instant.now().getEpochSecond());
    final String signature = signer("msg_3", horodatage, CORPS);

    controller.recevoirEvenement("msg_3", horodatage, signature, CORPS);
    final String etatApresEchec = etat("msg_3");
    controller.recevoirEvenement("msg_3", horodatage, signature, CORPS);
    controller.recevoirEvenement("msg_3", horodatage, signature, CORPS);

    assertEquals("echec_alerte", etatApresEchec);
    assertEquals("termine", etat("msg_3"));
    verify(alertes, times(2)).envoyerNotificationBounce("destinataire@test.fr");
    verify(journal, times(1)).logAdmin(eq("warn"), eq("web"), anyString(), anyMap());
  }

  @Test
  void recevoirEvenement_traceNonEcrite_rendLaReservationEtEcritLaTraceAuRejeu() throws Exception {
    doThrow(new IllegalStateException("base indisponible"))
        .doNothing()
        .when(journal)
        .logAdmin(eq("warn"), eq("web"), anyString(), anyMap());
    final String horodatage = String.valueOf(Instant.now().getEpochSecond());
    final String signature = signer("msg_6", horodatage, CORPS);

    final var echec = controller.recevoirEvenement("msg_6", horodatage, signature, CORPS);
    final var rejeu = controller.recevoirEvenement("msg_6", horodatage, signature, CORPS);

    assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, echec.getStatusCode());
    assertEquals(HttpStatus.OK, rejeu.getStatusCode());
    assertEquals("termine", etat("msg_6"));
    verify(journal, times(2)).logAdmin(eq("warn"), eq("web"), anyString(), anyMap());
  }

  @Test
  void recevoirEvenement_deuxLivraisonsSimultanees_sontTraiteesUneSeuleFois() throws Exception {
    final String horodatage = String.valueOf(Instant.now().getEpochSecond());
    final String signature = signer("msg_4", horodatage, CORPS);
    final CountDownLatch alerteEnCours = new CountDownLatch(1);
    final CountDownLatch liberation = new CountDownLatch(1);
    when(alertes.envoyerNotificationBounce("destinataire@test.fr"))
        .thenAnswer(_ -> {
          alerteEnCours.countDown();
          liberation.await(10, TimeUnit.SECONDS);
          return true;
        });
    final ExecutorService executeur = Executors.newSingleThreadExecutor();
    try {
      final Future<?> premiere =
          executeur.submit(
              () -> controller.recevoirEvenement("msg_4", horodatage, signature, CORPS));
      assertTrue(alerteEnCours.await(10, TimeUnit.SECONDS));

      // La première livraison tient encore l'événement : la seconde est acquittée sans effet.
      final var seconde = controller.recevoirEvenement("msg_4", horodatage, signature, CORPS);
      liberation.countDown();
      premiere.get(10, TimeUnit.SECONDS);

      assertEquals(HttpStatus.OK, seconde.getStatusCode());
      verify(alertes, times(1)).envoyerNotificationBounce("destinataire@test.fr");
    } finally {
      executeur.shutdownNow();
    }
  }

  private String etat(final String svixId) {
    return jdbc.queryForObject(
        "SELECT etat FROM webhooks_resend_recus WHERE svix_id = :id",
        Map.of("id", svixId),
        String.class);
  }

  // Une capture rejouée plus tard reste correctement signée : seul son âge la trahit.
  @Test
  void recevoirEvenement_signatureValideMaisAncienne_retourne401() throws Exception {
    final String horodatage = String.valueOf(Instant.now().getEpochSecond() - 3600);

    final var reponse =
        controller.recevoirEvenement(
            "msg_vieux", horodatage, signer("msg_vieux", horodatage, CORPS), CORPS);

    assertEquals(HttpStatus.UNAUTHORIZED, reponse.getStatusCode());
    verify(alertes, never()).envoyerNotificationBounce("destinataire@test.fr");
  }
}
