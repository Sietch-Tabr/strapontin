/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.resend.Resend;
import com.resend.services.emails.Emails;
import com.resend.services.emails.model.CreateEmailOptions;
import fr.strapontin.sources.ticketmaster.TicketmasterSource;
import fr.strapontin.worker.AbstractWorkerIntegrationTest;
import fr.strapontin.worker.ConfigServiceWorker;
import fr.strapontin.worker.LogsAdminWorker;
import fr.strapontin.worker.persister.RecalculerMatchesService;
import fr.strapontin.worker.quota.GestionQuotaResendWorker;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.ObjectMapper;

/**
 * Digest réel sur PostgreSQL : l'annulation d'une séance déjà annoncée part dans un seul
 * message, avec le signalement du dernier appareil retiré, et ne repart pas au cycle suivant.
 *
 * @since 3.2.3
 * @author Kwaite
 */
class NotificationDigestAnnulationIntegrationTest extends AbstractWorkerIntegrationTest {

  @MockitoBean TicketmasterSource ticketmasterSource;

  @Autowired private NamedParameterJdbcTemplate jdbc;
  @Autowired private LogsAdminWorker logsAdminWorker;
  @Autowired private RecalculerMatchesService recalcul;

  private Emails emails;
  private ConfigServiceWorker config;
  private NotificationDigestService service;

  @BeforeEach
  void preparer() {
    jdbc.update("DELETE FROM users", Map.of());
    jdbc.update("DELETE FROM artistes", Map.of());
    jdbc.update("DELETE FROM evenements", Map.of());
    config = mock(ConfigServiceWorker.class);
    when(config.lireConfig("RESEND_API_KEY")).thenReturn(Optional.of("re_test"));
    when(config.lireConfig("CONTACT_EMAIL")).thenReturn(Optional.of("contact@strapontin.fr"));
    when(config.lireConfig("PUBLIC_BASE_URL")).thenReturn(Optional.of("https://strapontin.fr"));
    when(config.lireConfig("VAPID_PUBLIC_KEY")).thenReturn(Optional.empty());
    when(config.lireConfig("VAPID_PRIVATE_KEY")).thenReturn(Optional.empty());
    final GestionQuotaResendWorker quota = mock(GestionQuotaResendWorker.class);
    when(quota.reserverEnvoi()).thenReturn(true);
    final Resend resend = mock(Resend.class);
    emails = mock(Emails.class);
    when(resend.emails()).thenReturn(emails);
    service =
        new NotificationDigestService(
            config,
            jdbc,
            new ObjectMapper(),
            logsAdminWorker,
            quota,
            _ -> resend,
            (_, _, _) -> {
              throw new IllegalArgumentException("push non configuré en test");
            });
  }

  // Un compte qui suit Julien Lieb, séance annoncée puis annulée, dernier appareil push retiré.
  private void annulationEtCanalPerdu(final String cause) {
    jdbc.update("INSERT INTO users (id, email) VALUES ('u1', 'u1@test.fr')", Map.of());
    jdbc.update(
        "INSERT INTO user_config (user_id, frequence_notifications, notif_artistes,"
            + " dernier_appareil_retire_le, cause_dernier_retrait_appareil)"
            + " VALUES ('u1', CAST('quotidien' AS frequence_notif), true,"
            + " now(), :cause)",
        Map.of("cause", cause));
    final UUID artisteId =
        jdbc.queryForObject(
            "INSERT INTO artistes (nom, nom_norm) VALUES ('Julien Lieb', 'julien lieb')"
                + " RETURNING id",
            Map.of(),
            UUID.class);
    jdbc.update(
        "INSERT INTO user_artistes (user_id, artiste_affiche, artiste_id)"
            + " VALUES ('u1', 'Julien Lieb', CAST(:id AS uuid))",
        Map.of("id", artisteId.toString()));
    final UUID evenementId =
        jdbc.queryForObject(
            "INSERT INTO evenements (artiste_norm, date, salle_norm, artiste_id)"
                + " VALUES ('julien lieb', CAST(:date AS date), 'pleyel', CAST(:id AS uuid))"
                + " RETURNING id",
            Map.of("date", LocalDate.now().plusMonths(3).toString(), "id", artisteId.toString()),
            UUID.class);
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, artiste_brut, salle_brut)"
            + " VALUES (CAST(:id AS uuid), CAST('ticketmaster' AS source_concert),"
            + " 'Julien Lieb', 'pleyel')",
        Map.of("id", evenementId.toString()));
    recalcul.recalculerMatches(null);
    jdbc.update(
        "UPDATE user_matches SET notification_envoyee_le = now(), annonce_envoyee = true",
        Map.of());
    jdbc.update("UPDATE evenements SET statut = 'cancelled'", Map.of());
    recalcul.recalculerMatches(null);
  }

  @Test
  void executerDigest_annulationEtCanalPerdu_unSeulMessageEtNeRepartPas() throws Exception {
    annulationEtCanalPerdu("abonnement expiré");

    service.executerDigest("quotidien");

    final ArgumentCaptor<CreateEmailOptions> options =
        ArgumentCaptor.forClass(CreateEmailOptions.class);
    verify(emails, times(1)).send(options.capture());
    assertEquals("Annulation d'un concert de vos artistes", options.getValue().getSubject());
    assertTrue(options.getValue().getHtml().contains("Votre compte"));
    assertTrue(options.getValue().getHtml().contains("abonnement expiré"));
    assertNotNull(
        jdbc.queryForObject(
            "SELECT avertissement_canal_perdu_le FROM user_config WHERE user_id = 'u1'",
            Map.of(),
            java.sql.Timestamp.class));
    assertEquals(
        "cancelled",
        jdbc.queryForObject("SELECT statut_notifie FROM user_matches", Map.of(), String.class));

    service.executerDigest("quotidien");

    verify(emails, times(1)).send(any(CreateEmailOptions.class));
  }

  // Concert d'un artiste suivi dans une salle suivie, cases au choix.
  private void concertSuiviDeuxFois(final boolean parArtistes, final boolean parSalles) {
    jdbc.update("INSERT INTO users (id, email) VALUES ('u1', 'u1@test.fr')", Map.of());
    jdbc.update(
        "INSERT INTO user_config (user_id, frequence_notifications, notif_artistes, notif_salles)"
            + " VALUES ('u1', CAST('quotidien' AS frequence_notif), :artistes, :salles)",
        Map.of("artistes", parArtistes, "salles", parSalles));
    final String salle = creerSalle("salle " + UUID.randomUUID(), null).toString();
    jdbc.update(
        "INSERT INTO user_salles (user_id, salle_id) VALUES ('u1', CAST(:id AS uuid))",
        Map.of("id", salle));
    final UUID artisteId =
        jdbc.queryForObject(
            "INSERT INTO artistes (nom, nom_norm) VALUES ('Tryo', 'tryo') RETURNING id",
            Map.of(),
            UUID.class);
    jdbc.update(
        "INSERT INTO user_artistes (user_id, artiste_affiche, artiste_id)"
            + " VALUES ('u1', 'Tryo', CAST(:id AS uuid))",
        Map.of("id", artisteId.toString()));
    final UUID evenementId =
        jdbc.queryForObject(
            "INSERT INTO evenements (artiste_norm, date, salle_norm, salle_id, artiste_id)"
                + " VALUES ('tryo', CAST(:date AS date), 'x', CAST(:salle AS uuid),"
                + " CAST(:artiste AS uuid)) RETURNING id",
            Map.of(
                "date",
                LocalDate.now().plusMonths(3).toString(),
                "salle",
                salle,
                "artiste",
                artisteId.toString()),
            UUID.class);
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, artiste_brut, salle_brut)"
            + " VALUES (CAST(:id AS uuid), CAST('ticketmaster' AS source_concert), 'Tryo', 'x')",
        Map.of("id", evenementId.toString()));
    recalcul.recalculerMatches(null);
  }

  @Test
  void executerDigest_abonneAuxSallesQuiSuitAussiLArtiste_estNotifie() throws Exception {
    concertSuiviDeuxFois(false, true);

    service.executerDigest("quotidien");

    verify(emails, times(1)).send(any(CreateEmailOptions.class));
  }

  @Test
  void executerDigest_emailSeulAReprendre_neRenvoieQueLEmailUneFois() throws Exception {
    concertSuiviDeuxFois(true, false);
    jdbc.update(
        "UPDATE user_matches SET notification_envoyee_le = now(), canal_a_reprendre = 'EMAIL'",
        Map.of());

    service.executerDigest("quotidien");
    service.executerDigest("quotidien");

    verify(emails, times(1)).send(any(CreateEmailOptions.class));
    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT count(*) FROM user_matches WHERE canal_a_reprendre IS NOT NULL",
            Map.of(),
            Integer.class));
  }

  @Test
  void executerDigest_pushSeulAReprendre_nEnvoiePasDEmail() throws Exception {
    concertSuiviDeuxFois(true, false);
    jdbc.update(
        "UPDATE user_matches SET notification_envoyee_le = now(), canal_a_reprendre = 'PUSH'",
        Map.of());

    service.executerDigest("quotidien");

    verify(emails, never()).send(any(CreateEmailOptions.class));
  }

  @Test
  void executerDigest_canalAReprendreCoupeDepuis_estAbandonne() throws Exception {
    concertSuiviDeuxFois(true, false);
    jdbc.update(
        "UPDATE user_matches SET notification_envoyee_le = now(), canal_a_reprendre = 'PUSH'",
        Map.of());

    service.executerDigest("quotidien");

    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT count(*) FROM user_matches WHERE canal_a_reprendre IS NOT NULL",
            Map.of(),
            Integer.class));
  }

  @Test
  void executerDigest_concertDUneSousSalleDuComplexeSuivi_estNotifie() throws Exception {
    jdbc.update("INSERT INTO users (id, email) VALUES ('u1', 'u1@test.fr')", Map.of());
    jdbc.update(
        "INSERT INTO user_config (user_id, frequence_notifications, notif_salles)"
            + " VALUES ('u1', CAST('quotidien' AS frequence_notif), true)",
        Map.of());
    final UUID complexe = creerSalle("complexe " + UUID.randomUUID(), null);
    final UUID sousSalle = creerSalle("sous salle " + UUID.randomUUID(), complexe.toString());
    jdbc.update(
        "INSERT INTO user_salles (user_id, salle_id) VALUES ('u1', CAST(:id AS uuid))",
        Map.of("id", complexe.toString()));
    final UUID evenementId =
        jdbc.queryForObject(
            "INSERT INTO evenements (artiste_norm, date, salle_norm, salle_id)"
                + " VALUES ('julien lieb', CAST(:date AS date), 'x', CAST(:id AS uuid))"
                + " RETURNING id",
            Map.of("date", LocalDate.now().plusMonths(3).toString(), "id", sousSalle.toString()),
            UUID.class);
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, artiste_brut, salle_brut)"
            + " VALUES (CAST(:id AS uuid), CAST('ticketmaster' AS source_concert),"
            + " 'Julien Lieb', 'x')",
        Map.of("id", evenementId.toString()));
    recalcul.recalculerMatches(null);

    service.executerDigest("quotidien");

    verify(emails, times(1)).send(any(CreateEmailOptions.class));
  }

  @Test
  void executerDigest_artisteSuiviSurLePlateau_estNommeDansLeMessage() throws Exception {
    jdbc.update("INSERT INTO users (id, email) VALUES ('u1', 'u1@test.fr')", Map.of());
    jdbc.update(
        "INSERT INTO user_config (user_id, frequence_notifications, notif_artistes)"
            + " VALUES ('u1', CAST('quotidien' AS frequence_notif), true)",
        Map.of());
    final UUID tryo =
        jdbc.queryForObject(
            "INSERT INTO artistes (nom, nom_norm) VALUES ('Tryo', 'tryo') RETURNING id",
            Map.of(),
            UUID.class);
    jdbc.update(
        "INSERT INTO user_artistes (user_id, artiste_affiche, artiste_id)"
            + " VALUES ('u1', 'Tryo', CAST(:id AS uuid))",
        Map.of("id", tryo.toString()));
    final UUID evenementId =
        jdbc.queryForObject(
            "INSERT INTO evenements (artiste_norm, date, salle_norm)"
                + " VALUES ('ensemble', CAST(:date AS date), 'kilowatt') RETURNING id",
            Map.of("date", LocalDate.now().plusMonths(3).toString()),
            UUID.class);
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, artiste_brut, salle_brut)"
            + " VALUES (CAST(:id AS uuid), CAST('ticketmaster' AS source_concert),"
            + " 'Ensemble !!!', 'Kilowatt')",
        Map.of("id", evenementId.toString()));
    jdbc.update(
        "INSERT INTO evenement_artistes (evenement_id, artiste_norm, artiste_nom, artiste_id)"
            + " VALUES (CAST(:id AS uuid), 'tryo', 'Tryo', CAST(:artiste AS uuid))",
        Map.of("id", evenementId.toString(), "artiste", tryo.toString()));
    recalcul.recalculerMatches(null);

    service.executerDigest("quotidien");

    final ArgumentCaptor<CreateEmailOptions> options =
        ArgumentCaptor.forClass(CreateEmailOptions.class);
    verify(emails).send(options.capture());
    assertTrue(options.getValue().getHtml().contains("Ensemble !!! (avec Tryo)"));
    assertTrue(options.getValue().getText().contains("Ensemble !!! (avec Tryo)"));
  }

  @Test
  void executerDigest_nombreuxArtistesSuivisSurLePlateau_enNommeTrois() throws Exception {
    jdbc.update("INSERT INTO users (id, email) VALUES ('u1', 'u1@test.fr')", Map.of());
    jdbc.update(
        "INSERT INTO user_config (user_id, frequence_notifications, notif_artistes)"
            + " VALUES ('u1', CAST('quotidien' AS frequence_notif), true)",
        Map.of());
    final UUID evenementId =
        jdbc.queryForObject(
            "INSERT INTO evenements (artiste_norm, date, salle_norm)"
                + " VALUES ('festival', CAST(:date AS date), 'parc') RETURNING id",
            Map.of("date", LocalDate.now().plusMonths(3).toString()),
            UUID.class);
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, artiste_brut, salle_brut)"
            + " VALUES (CAST(:id AS uuid), CAST('ticketmaster' AS source_concert),"
            + " 'Festival', 'Parc')",
        Map.of("id", evenementId.toString()));
    for (final String nom : java.util.List.of("Delta", "Alpha", "Charlie", "Bravo")) {
      // Après une fusion d'artistes, le plateau porte deux libellés du même artiste.
      final String variante = nom + " bis";
      final String id =
          jdbc.queryForObject(
              "INSERT INTO artistes (nom, nom_norm) VALUES (:n, lower(:n)) RETURNING id",
              Map.of("n", nom),
              String.class);
      jdbc.update(
          "INSERT INTO user_artistes (user_id, artiste_affiche, artiste_id)"
              + " VALUES ('u1', :n, CAST(:id AS uuid))",
          Map.of("n", nom, "id", id));
      jdbc.update(
          "INSERT INTO evenement_artistes (evenement_id, artiste_norm, artiste_nom, artiste_id)"
              + " VALUES (CAST(:e AS uuid), lower(:n), :n, CAST(:id AS uuid))",
          Map.of("e", evenementId.toString(), "n", nom, "id", id));
      jdbc.update(
          "INSERT INTO evenement_artistes (evenement_id, artiste_norm, artiste_nom, artiste_id)"
              + " VALUES (CAST(:e AS uuid), lower(:v), :v, CAST(:id AS uuid))",
          Map.of("e", evenementId.toString(), "v", variante, "id", id));
    }
    recalcul.recalculerMatches(null);

    service.executerDigest("quotidien");

    final ArgumentCaptor<CreateEmailOptions> options =
        ArgumentCaptor.forClass(CreateEmailOptions.class);
    verify(emails).send(options.capture());
    assertTrue(options.getValue().getText().contains("Festival (avec Alpha, Bravo, Charlie…)"));
  }

  private UUID creerSalle(final String cle, final String parentId) {
    return jdbc.queryForObject(
        "INSERT INTO salles (salle_cle, nom, nom_norm, salle_parent_id)"
            + " VALUES (:cle, :cle, :cle, CAST(:parent AS uuid)) RETURNING id",
        new org.springframework.jdbc.core.namedparam.MapSqlParameterSource()
            .addValue("cle", cle)
            .addValue("parent", parentId),
        UUID.class);
  }

  private void seanceSuivie(final String date) {
    jdbc.update("INSERT INTO users (id, email) VALUES ('u1', 'u1@test.fr')", Map.of());
    jdbc.update(
        "INSERT INTO user_config (user_id, frequence_notifications, notif_artistes,"
            + " notif_artistes_push)"
            + " VALUES ('u1', CAST('quotidien' AS frequence_notif), true, true)",
        Map.of());
    final UUID tryo =
        jdbc.queryForObject(
            "INSERT INTO artistes (nom, nom_norm) VALUES ('Tryo', 'tryo') RETURNING id",
            Map.of(),
            UUID.class);
    jdbc.update(
        "INSERT INTO user_artistes (user_id, artiste_affiche, artiste_id)"
            + " VALUES ('u1', 'Tryo', CAST(:id AS uuid))",
        Map.of("id", tryo.toString()));
    final UUID evenementId =
        jdbc.queryForObject(
            "INSERT INTO evenements (artiste_norm, date, salle_norm, artiste_id)"
                + " VALUES ('tryo', CAST(:date AS date), 'pleyel', CAST(:id AS uuid))"
                + " RETURNING id",
            Map.of("date", date, "id", tryo.toString()),
            UUID.class);
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, artiste_brut, salle_brut)"
            + " VALUES (CAST(:id AS uuid), CAST('ticketmaster' AS source_concert),"
            + " 'Tryo', 'pleyel')",
        Map.of("id", evenementId.toString()));
    jdbc.update(
        "INSERT INTO user_matches (user_id, concert_id) VALUES ('u1', CAST(:id AS uuid))",
        Map.of("id", evenementId.toString()));
  }

  @Test
  void executerDigest_seancePassee_nEstPasNotifiee() throws Exception {
    seanceSuivie(LocalDate.now().minusDays(2).toString());

    service.executerDigest("quotidien");

    verify(emails, never()).send(any(CreateEmailOptions.class));
  }

  @Test
  void executerDigest_pushEnErreurApresLEmail_neRenvoiePasLEmail() throws Exception {
    seanceSuivie(LocalDate.now().plusMonths(2).toString());
    when(config.lireConfig("VAPID_PUBLIC_KEY"))
        .thenThrow(new IllegalStateException("clé illisible"))
        .thenReturn(Optional.empty());

    service.executerDigest("quotidien");
    service.executerDigest("quotidien");

    verify(emails, times(1)).send(any(CreateEmailOptions.class));
  }

  @Test
  void executerDigest_deuxAppelsSimultanes_unSeulEmail() throws Exception {
    seanceSuivie(LocalDate.now().plusMonths(2).toString());
    when(emails.send(any(CreateEmailOptions.class)))
        .thenAnswer(_ -> {
          Thread.sleep(500);
          return null;
        });
    final Thread premier = Thread.ofVirtual().start(() -> service.executerDigest("quotidien"));
    final Thread second = Thread.ofVirtual().start(() -> service.executerDigest("quotidien"));

    premier.join();
    second.join();

    verify(emails, times(1)).send(any(CreateEmailOptions.class));
  }
}
