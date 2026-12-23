/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fr.strapontin.core.ClientWebPush;
import fr.strapontin.core.FournisseurBouncyCastle;
import fr.strapontin.sources.ticketmaster.TicketmasterSource;
import fr.strapontin.worker.AbstractWorkerIntegrationTest;
import fr.strapontin.worker.ConfigServiceWorker;
import fr.strapontin.worker.LogsAdminWorker;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Plage silencieuse du push sur base réelle : un envoi de nuit est retenu, puis part à 7 h sans
 * perte ni doublon.
 *
 * @since 3.0.6
 * @author Kwaite
 */
class PushDifferesIntegrationTest extends AbstractWorkerIntegrationTest {

  // 23 h 30 à Paris (UTC+2) : dans la plage ; 7 h 00 : la plage est terminée.
  private static final Instant NUIT = Instant.parse("2026-10-17T21:30:00Z");
  private static final Instant SEPT_HEURES = Instant.parse("2026-10-18T05:00:00Z");

  @MockitoBean TicketmasterSource ticketmasterSource;

  @Autowired private NamedParameterJdbcTemplate jdbc;
  @Autowired private LogsAdminWorker logsAdminWorker;

  private ConfigServiceWorker configService;
  private ClientWebPush pushService;
  private NotificationDigestService.ConcertNotif concert;

  @BeforeEach
  void setUp() throws Exception {
    // Le fournisseur est enregistré au démarrage du worker, pas par le contexte de test.
    FournisseurBouncyCastle.garantir();
    jdbc.update("DELETE FROM push_differes", Map.of());
    jdbc.update("DELETE FROM push_abonnements", Map.of());
    jdbc.update("DELETE FROM evenements", Map.of());
    jdbc.update("DELETE FROM users WHERE id = 'u-nuit'", Map.of());
    jdbc.update(
        "INSERT INTO users (id, username, email) VALUES ('u-nuit', 'u-nuit', 'n@test.fr')",
        Map.of());
    preferences("quotidien", true);
    configService = mock(ConfigServiceWorker.class);
    when(configService.lireConfig("VAPID_PUBLIC_KEY")).thenReturn(Optional.of("pub"));
    when(configService.lireConfig("VAPID_PRIVATE_KEY")).thenReturn(Optional.of("priv"));
    when(configService.lireConfig("PUBLIC_BASE_URL")).thenReturn(Optional.of("https://exemple.fr"));
    when(configService.lireConfig("CONTACT_EMAIL")).thenReturn(Optional.of("c@exemple.fr"));
    pushService = mock(ClientWebPush.class);
    when(pushService.envoyer(any(), any(), any(), any()))
        .thenReturn(new ClientWebPush.Reponse(201, ""));

    final UUID id =
        jdbc.queryForObject(
            "INSERT INTO evenements (artiste_norm, date, salle_norm, dept)"
                + " VALUES ('groupe nuit', CURRENT_DATE + 30, 'salle', '75') RETURNING id",
            Map.of(),
            UUID.class);
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, url, artiste_brut, salle_brut)"
            + " VALUES (CAST(:id AS uuid), CAST('ticketmaster' AS source_concert), 'https://x/1',"
            + " 'Groupe Nuit', 'Salle')",
        Map.of("id", id.toString()));
    concert =
        new NotificationDigestService.ConcertNotif(
            "Groupe Nuit",
            "2026-11-16",
            "Salle",
            "Paris",
            "https://x/1",
            id.toString(),
            "groupe nuit",
            "ARTISTE",
            "onsale",
            false);
  }

  private void abonner() {
    jdbc.update(
        "INSERT INTO push_abonnements (user_id, endpoint, p256dh, auth)"
            + " VALUES ('u-nuit', 'https://fcm.googleapis.com/fcm/send/abc',"
            + " 'BNcRdreALRFXTkOOUHK1EtK2wtaz5Ry4YfYCA_0QTpQtUbVlUls0VJXg7A8u-Ts1XbjhazAkj7I99e8Q"
            + "cYP7DkM', 'tBHItJI5svbpez7KI4CCXg')",
        Map.of());
  }

  private NotificationPushDigestService service(final Instant instant) {
    return new NotificationPushDigestService(
        configService,
        jdbc,
        logsAdminWorker,
        (_, _, _) -> pushService,
        Clock.fixed(instant, ZoneOffset.UTC));
  }

  private long retenus() {
    return jdbc.queryForObject("SELECT count(*) FROM push_differes", Map.of(), Long.class);
  }

  @Test
  void envoyerDifferes_artisteSuiviSurLePlateau_leNomme() throws Exception {
    abonner();
    jdbc.update("DELETE FROM artistes WHERE nom_norm = 'tryo nuit'", Map.of());
    final UUID tryo =
        jdbc.queryForObject(
            "INSERT INTO artistes (nom, nom_norm) VALUES ('Tryo', 'tryo nuit') RETURNING id",
            Map.of(),
            UUID.class);
    jdbc.update(
        "INSERT INTO user_artistes (user_id, artiste_affiche, artiste_id)"
            + " VALUES ('u-nuit', 'Tryo', CAST(:id AS uuid))",
        Map.of("id", tryo.toString()));
    jdbc.update(
        "INSERT INTO evenement_artistes (evenement_id, artiste_norm, artiste_nom, artiste_id)"
            + " VALUES (CAST(:id AS uuid), 'tryo nuit', 'Tryo', CAST(:artiste AS uuid))",
        Map.of("id", concert.concertId(), "artiste", tryo.toString()));
    service(NUIT).envoyerPush("u-nuit", List.of(concert));

    service(SEPT_HEURES).envoyerDifferes();

    final org.mockito.ArgumentCaptor<String> charge =
        org.mockito.ArgumentCaptor.forClass(String.class);
    verify(pushService).envoyer(any(), any(), any(), charge.capture());
    assertTrue(charge.getValue().contains("Groupe Nuit (avec Tryo)"), charge.getValue());
  }

  @Test
  void envoyerPush_enPlageSilencieuse_retientLEnvoiSansRienEnvoyer() throws Exception {
    abonner();

    final boolean pris = service(NUIT).envoyerPush("u-nuit", List.of(concert));

    assertTrue(pris);
    assertEquals(1, retenus());
    verify(pushService, never()).envoyer(any(), any(), any(), any());
  }

  @Test
  void envoyerPush_enPlageSilencieuseSansAppareil_neRetientRien() {
    final boolean pris = service(NUIT).envoyerPush("u-nuit", List.of(concert));

    assertFalse(pris);
    assertEquals(0, retenus());
  }

  @Test
  void envoyerDifferes_aSeptHeures_envoieUneFoisPuisEfface() throws Exception {
    abonner();
    service(NUIT).envoyerPush("u-nuit", List.of(concert));

    final int utilisateurs = service(SEPT_HEURES).envoyerDifferes();

    assertEquals(1, utilisateurs);
    assertEquals(0, retenus());
    verify(pushService).envoyer(any(), any(), any(), any());
    assertEquals(0, service(SEPT_HEURES).envoyerDifferes());
  }

  @Test
  void envoyerDifferes_toujoursDansLaPlage_neToucheARien() throws Exception {
    abonner();
    service(NUIT).envoyerPush("u-nuit", List.of(concert));

    assertEquals(0, service(Instant.parse("2026-10-18T03:00:00Z")).envoyerDifferes());

    assertEquals(1, retenus());
    verify(pushService, never()).envoyer(any(), any(), any(), any());
  }

  @Test
  void envoyerPush_enJournee_envoieImmediatement() throws Exception {
    abonner();

    final boolean pris =
        service(Instant.parse("2026-10-17T12:00:00Z")).envoyerPush("u-nuit", List.of(concert));

    assertTrue(pris);
    assertEquals(0, retenus());
    verify(pushService).envoyer(any(), any(), any(), any());
  }

  // La retenue ne garde que l'identifiant : la nature du message se relit à 7 h dans la fiche.
  @Test
  void envoyerDifferes_annulationRetenue_partSousUnTitreDAnnulation() throws Exception {
    abonner();
    jdbc.update("UPDATE evenements SET statut = 'cancelled'", Map.of());
    service(NUIT).envoyerPush("u-nuit", List.of(concert));

    service(SEPT_HEURES).envoyerDifferes();

    final ArgumentCaptor<String> charge = ArgumentCaptor.forClass(String.class);
    verify(pushService).envoyer(any(), any(), any(), charge.capture());
    assertTrue(charge.getValue().contains("Annulation : Groupe Nuit"));
  }

  // Un seul push par compte : annulation en tête, titre qui compte les deux natures.
  @Test
  void envoyerPush_annulationEtAnnonce_unSeulPushAnnulationEnTete() throws Exception {
    abonner();
    final NotificationDigestService.ConcertNotif annulation =
        new NotificationDigestService.ConcertNotif(
            "Autre Groupe",
            "2026-11-20",
            "Salle",
            "Paris",
            "https://x/2",
            concert.concertId(),
            "autre groupe",
            "ARTISTE",
            "cancelled",
            false);

    service(Instant.parse("2026-10-17T12:00:00Z"))
        .envoyerPush("u-nuit", List.of(concert, annulation));

    final ArgumentCaptor<String> charge = ArgumentCaptor.forClass(String.class);
    verify(pushService).envoyer(any(), any(), any(), charge.capture());
    assertTrue(charge.getValue().contains("1 annulation et 1 nouveau concert"));
    assertTrue(
        charge.getValue().indexOf("Autre Groupe") < charge.getValue().indexOf("Groupe Nuit"));
  }

  private void preferences(final String frequence, final boolean push) {
    jdbc.update(
        "INSERT INTO user_config (user_id, frequence_notifications, notif_artistes_push)"
            + " VALUES ('u-nuit', CAST(:frequence AS frequence_notif), :push)"
            + " ON CONFLICT (user_id) DO UPDATE SET frequence_notifications ="
            + " EXCLUDED.frequence_notifications, notif_artistes_push ="
            + " EXCLUDED.notif_artistes_push",
        Map.of("frequence", frequence, "push", push));
  }

  @Test
  void envoyerDifferes_pushCoupeDepuisLaRetenue_nEnvoieRien() throws Exception {
    abonner();
    service(NUIT).envoyerPush("u-nuit", List.of(concert));
    preferences("jamais", false);

    service(SEPT_HEURES).envoyerDifferes();

    verify(pushService, never()).envoyer(any(), any(), any(), any());
  }

  @Test
  void envoyerDifferes_concertMasqueDepuisLaRetenue_nEnvoieRien() throws Exception {
    abonner();
    service(NUIT).envoyerPush("u-nuit", List.of(concert));
    jdbc.update(
        "INSERT INTO user_matches (user_id, concert_id, masque_le)"
            + " VALUES ('u-nuit', CAST(:id AS uuid), now())",
        Map.of("id", concert.concertId()));

    service(SEPT_HEURES).envoyerDifferes();

    verify(pushService, never()).envoyer(any(), any(), any(), any());
  }
}
