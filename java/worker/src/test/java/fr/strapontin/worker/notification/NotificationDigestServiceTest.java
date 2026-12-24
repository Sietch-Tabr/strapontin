/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.notification;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.*;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.resend.Resend;
import com.resend.services.emails.Emails;
import com.resend.services.emails.model.CreateEmailOptions;
import fr.strapontin.core.ClientWebPush;
import fr.strapontin.core.FournisseurBouncyCastle;
import fr.strapontin.worker.ConfigServiceWorker;
import fr.strapontin.worker.LogsAdminWorker;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import tools.jackson.databind.ObjectMapper;

/**
 * Tests unitaires de [NotificationDigestService] avec mocks Mockito.
 *
 * @since 2.0.1
 * @author Kwaite
 */
@ExtendWith(MockitoExtension.class)
class NotificationDigestServiceTest {

  // Hors plage silencieuse : ces tests vérifient l'envoi, pas la rétention de nuit.
  private static final java.time.Clock HORLOGE_JOURNEE =
      java.time.Clock.fixed(
          java.time.Instant.parse("2026-10-17T12:00:00Z"), java.time.ZoneOffset.UTC);

  static {
    // BouncyCastle est enregistré par WorkerApplication#main, absent de ce test
    // : un vrai Notification en a besoin pour parser p256dh.
    FournisseurBouncyCastle.garantir();
  }

  @Mock private ConfigServiceWorker configService;
  @Mock private NamedParameterJdbcTemplate jdbc;
  @Mock private LogsAdminWorker logsAdminWorker;
  @Mock private fr.strapontin.worker.quota.GestionQuotaResendWorker gestionQuotaResendWorker;

  private NotificationDigestService service;

  @BeforeEach
  void init() {
    lenient().when(gestionQuotaResendWorker.reserverEnvoi()).thenReturn(true);
    service =
        new NotificationDigestService(
            configService, jdbc, new ObjectMapper(), logsAdminWorker, gestionQuotaResendWorker);
  }

  // push totalement ignoré (VAPID absent) — aucun appel tenté, aucune remontée de bilan.
  @Test
  void executerDigest_vapidAbsent_nInsereAucunBilanPush() {
    when(jdbc.queryForList(anyString(), anyMap())).thenReturn(List.of(ligneTest("u1")));
    when(configService.lireConfig("RESEND_API_KEY")).thenReturn(Optional.empty());
    when(configService.lireConfig("VAPID_PUBLIC_KEY")).thenReturn(Optional.empty());
    when(configService.lireConfig("VAPID_PRIVATE_KEY")).thenReturn(Optional.empty());

    service.executerDigest("quotidien");

    verify(logsAdminWorker, never()).inserer(anyString(), anyString(), anyString(), any());
  }

  @Test
  void executerDigest_sansMatches_nAppellePasConfigService() {
    when(jdbc.queryForList(anyString(), anyMap())).thenReturn(List.of());

    service.executerDigest("quotidien");

    verify(configService, never()).lireConfig(eq("RESEND_API_KEY"));
    verify(configService, never()).lireConfig(eq("VAPID_PUBLIC_KEY"));
  }

  @Test
  void executerDigest_resendAbsent_emailIgnore() {
    when(jdbc.queryForList(anyString(), anyMap())).thenReturn(List.of(ligneTest("u1")));
    when(configService.lireConfig("RESEND_API_KEY")).thenReturn(Optional.empty());
    when(configService.lireConfig("VAPID_PUBLIC_KEY")).thenReturn(Optional.empty());
    when(configService.lireConfig("VAPID_PRIVATE_KEY")).thenReturn(Optional.empty());
    lenient().when(jdbc.update(anyString(), anyMap())).thenReturn(1);

    assertDoesNotThrow(() -> service.executerDigest("quotidien"));

    verify(configService, atLeastOnce()).lireConfig("RESEND_API_KEY");
    // Rien n'est parti : la correspondance reste à notifier.
    verify(jdbc, never()).update(contains("notification_envoyee_le = now()"), anyMap());
  }

  @Test
  void executerDigest_vapidAbsent_pushIgnore() {
    when(jdbc.queryForList(anyString(), anyMap())).thenReturn(List.of(ligneTest("u2")));
    when(configService.lireConfig("RESEND_API_KEY")).thenReturn(Optional.empty());
    when(configService.lireConfig("VAPID_PUBLIC_KEY")).thenReturn(Optional.empty());
    when(configService.lireConfig("VAPID_PRIVATE_KEY")).thenReturn(Optional.empty());
    lenient().when(jdbc.update(anyString(), anyMap())).thenReturn(1);

    assertDoesNotThrow(() -> service.executerDigest("quotidien"));

    verify(configService, atLeastOnce()).lireConfig("VAPID_PUBLIC_KEY");
    // Rien n'est parti : la correspondance reste à notifier.
    verify(jdbc, never()).update(contains("notification_envoyee_le = now()"), anyMap());
  }

  @Test
  void construirePayloadPush_unConcert_contientArtisteEtSalle() throws Exception {
    final var concert =
        new NotificationDigestService.ConcertNotif(
            "Stromae",
            "2026-09-15",
            "Olympia",
            "Paris",
            "https://example.com",
            UUID.randomUUID().toString(),
            "stromae",
            "ARTISTE",
            null,
            false);

    final String payload = invoquerPayloadPush(List.of(concert), "https://strapontin.exemple.fr");

    assertTrue(payload.contains("Stromae"), "Le payload push doit contenir l'artiste");
    assertTrue(payload.contains("Olympia"), "Le payload push doit contenir la salle");
    assertTrue(payload.contains("\"title\""), "Le payload push doit avoir un champ title");
    assertTrue(payload.contains("\"body\""), "Le payload push doit avoir un champ body");
    assertTrue(
        payload.contains("/?ancre=artiste-stromae"), "L'URL push doit pointer sur l'ancre accueil");
  }

  @Test
  void construirePayloadPush_plusieursConcerts_contientNombre() throws Exception {
    final var c1 =
        new NotificationDigestService.ConcertNotif(
            "Stromae",
            "2026-09-15",
            "Olympia",
            "Paris",
            null,
            UUID.randomUUID().toString(),
            "stromae",
            "ARTISTE",
            null,
            false);
    final var c2 =
        new NotificationDigestService.ConcertNotif(
            "Aya Nakamura",
            "2026-10-01",
            "Accor Arena",
            "Paris",
            null,
            UUID.randomUUID().toString(),
            "aya nakamura",
            "ARTISTE",
            null,
            false);

    final String payload = invoquerPayloadPush(List.of(c1, c2), "https://strapontin.exemple.fr");

    assertTrue(
        payload.contains("Stromae et 1 autre concert viennent d'être annoncés"),
        "Le titre doit nommer le premier artiste et le nombre des autres concerts");
  }

  @Test
  void construirePayloadPush_plusieursConcertsAvecPrevente_mentionnePreventeSurLaLigneConcernee()
      throws Exception {
    final var enPrevente =
        new NotificationDigestService.ConcertNotif(
            "Stromae",
            "2026-09-15",
            "Olympia",
            "Paris",
            null,
            UUID.randomUUID().toString(),
            "stromae",
            "ARTISTE",
            "presale",
            false);
    final var enVente =
        new NotificationDigestService.ConcertNotif(
            "Aya Nakamura",
            "2026-10-01",
            "Accor Arena",
            "Paris",
            null,
            UUID.randomUUID().toString(),
            "aya nakamura",
            "ARTISTE",
            "onsale",
            false);

    final String payload =
        invoquerPayloadPush(List.of(enPrevente, enVente), "https://strapontin.exemple.fr");

    assertTrue(
        payload.contains("Stromae · mardi 15 septembre 2026 · Olympia, Paris · Prévente"),
        "La ligne du concert en prévente doit mentionner Prévente");
    assertEquals(
        1,
        payload.split("Prévente", -1).length - 1,
        "Seule la ligne du concert en prévente doit mentionner Prévente");
  }

  @Test
  void construirePayloadPush_changementArtiste_insereLigneVideDeSeparation() throws Exception {
    final var c1 =
        new NotificationDigestService.ConcertNotif(
            "Stromae",
            "2026-09-15",
            "Olympia",
            "Paris",
            null,
            UUID.randomUUID().toString(),
            "stromae",
            "ARTISTE",
            null,
            false);
    final var c2 =
        new NotificationDigestService.ConcertNotif(
            "Stromae",
            "2026-09-20",
            "Accor Arena",
            "Paris",
            null,
            UUID.randomUUID().toString(),
            "stromae",
            "ARTISTE",
            null,
            false);
    final var c3 =
        new NotificationDigestService.ConcertNotif(
            "Aya Nakamura",
            "2026-10-01",
            "Zénith Paris",
            "Paris",
            null,
            UUID.randomUUID().toString(),
            "aya nakamura",
            "ARTISTE",
            null,
            false);

    final String payload =
        invoquerPayloadPush(List.of(c1, c2, c3), "https://strapontin.exemple.fr");
    final String corps = payload.split("\"body\":\"")[1].split("\",\"icon\"")[0];

    assertEquals(1, corps.split("\\\\n\\\\n", -1).length - 1, "Une seule rupture entre artistes");
  }

  @Test
  void construirePayloadPush_concertDeSalle_urlPointeVersSpectacles() throws Exception {
    final var concert =
        new NotificationDigestService.ConcertNotif(
            "Divers",
            "2026-11-10",
            "Olympia",
            "Paris",
            null,
            UUID.randomUUID().toString(),
            "divers",
            "SALLE",
            null,
            false);

    final String payload = invoquerPayloadPush(List.of(concert), "https://strapontin.exemple.fr");

    assertTrue(
        payload.contains("/spectacles?source=salles"),
        "L'URL push d'un concert de salle doit pointer vers /spectacles?source=salles");
  }

  /**
   * l'URL absolue (préfixée par baseUrl) cassait router.push côté service worker — les
   * listeners main.js/App.vue passent l'URL telle quelle, qui ne matche aucune route déclarée
   * avec un schéma https:// en préfixe. icon reste préfixé par baseUrl (résolu par le SW dans les
   * deux cas), seule url doit désormais être un chemin relatif.
   */
  @Test
  void construirePayloadPush_baseUrlConfiguree_urlEstRelativeMemeAvecBaseUrl() throws Exception {
    final var concert =
        new NotificationDigestService.ConcertNotif(
            "Stromae",
            "2026-09-15",
            "Olympia",
            "Paris",
            "https://example.com",
            UUID.randomUUID().toString(),
            "stromae",
            "ARTISTE",
            null,
            false);

    final String payload = invoquerPayloadPush(List.of(concert), "https://strapontin.exemple.fr");

    assertTrue(payload.contains("\"url\":\"/?ancre=artiste-stromae\""), payload);
    assertFalse(
        payload.contains("\"url\":\"https://strapontin.exemple.fr"),
        "url ne doit plus être préfixée par baseUrl : " + payload);
    assertTrue(
        payload.contains("\"icon\":\"https://strapontin.exemple.fr/images/icon-192.png\""),
        "icon doit rester préfixée par baseUrl : " + payload);
  }

  @Test
  void construireCorpsEmail_formatHtml_contientArtiste() throws Exception {
    final var concert =
        new NotificationDigestService.ConcertNotif(
            "Indochine",
            "2026-08-20",
            "Zénith Paris",
            "Paris",
            "https://example.com",
            UUID.randomUUID().toString(),
            "indochine",
            "ARTISTE",
            null,
            false);

    final String html =
        invoquerCorpsEmail("1 nouveau concert", List.of(concert), "https://strapontin.exemple.fr");

    assertTrue(html.contains("<!DOCTYPE html>"), "L'email doit être du HTML valide");
    assertTrue(html.contains("Indochine"), "L'email doit contenir l'artiste");
    assertTrue(html.contains("Zénith Paris"), "L'email doit contenir la salle");
    assertTrue(html.contains("https://example.com"), "L'email doit contenir le lien billet");
  }

  @Test
  void construireCorpsEmail_sujetAvecBalise_estEchappeDansLeTitreEtLEntete() throws Exception {
    final String sujet = "<script>alert(1)</script> & Cie en concert à Paris";
    final var concert =
        new NotificationDigestService.ConcertNotif(
            "Cie",
            "2026-08-20",
            "Zénith Paris",
            "Paris",
            "https://example.com",
            UUID.randomUUID().toString(),
            "cie",
            "ARTISTE",
            null,
            false);

    final String html =
        invoquerCorpsEmail(sujet, List.of(concert), "https://strapontin.exemple.fr");

    assertFalse(html.contains("<script>"), "Le sujet ne doit jamais ouvrir une balise");
    assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt; &amp; Cie"));
  }

  private static NotificationDigestService.ConcertNotif concertPass(final String statut) {
    return new NotificationDigestService.ConcertNotif(
        "Kyo",
        "2098-05-15",
        "Parc de la Villette",
        "Paris",
        "https://example.com",
        UUID.randomUUID().toString(),
        "kyo",
        "ARTISTE",
        statut,
        true);
  }

  @Test
  void etiquette_dateAConfirmerSansStatut_ditLePass() {
    assertEquals(
        CompositionMessage.ETIQUETTE_DATE_A_CONFIRMER,
        CompositionMessage.etiquette(concertPass(null)));
  }

  @Test
  void etiquette_dateAConfirmerEtPrevente_reunitLesDeux() {
    assertEquals(
        "Prévente · " + CompositionMessage.ETIQUETTE_DATE_A_CONFIRMER,
        CompositionMessage.etiquette(concertPass("presale")));
  }

  @Test
  void construireCorpsEmail_dateAConfirmer_signaleLePass() throws Exception {
    final String html =
        invoquerCorpsEmail(
            "1 nouveau concert", List.of(concertPass(null)), "https://strapontin.exemple.fr");

    assertTrue(html.contains(CompositionMessage.ETIQUETTE_DATE_A_CONFIRMER));
  }

  @Test
  void construireCorpsEmail_changementArtiste_ajouteRuptureVisuelle() throws Exception {
    final var c1 =
        new NotificationDigestService.ConcertNotif(
            "Daft Punk",
            "2026-09-15",
            "Bercy",
            "Paris",
            null,
            UUID.randomUUID().toString(),
            "daft punk",
            "ARTISTE",
            null,
            false);
    final var c2 =
        new NotificationDigestService.ConcertNotif(
            "Téléphone",
            "2026-10-01",
            "Zénith Paris",
            "Paris",
            null,
            UUID.randomUUID().toString(),
            "telephone",
            "ARTISTE",
            null,
            false);

    final String html =
        invoquerCorpsEmail("2 nouveaux concerts", List.of(c1, c2), "https://strapontin.exemple.fr");

    assertEquals(
        1,
        html.split("border-top:2px solid #ddd", -1).length - 1,
        "Une seule rupture visuelle doit être ajoutée, au changement d'artiste");
  }

  @Test
  void construireCorpsEmail_memeArtiste_neContientAucuneRuptureVisuelle() throws Exception {
    final var c1 =
        new NotificationDigestService.ConcertNotif(
            "Daft Punk",
            "2026-09-15",
            "Bercy",
            "Paris",
            null,
            UUID.randomUUID().toString(),
            "daft punk",
            "ARTISTE",
            null,
            false);
    final var c2 =
        new NotificationDigestService.ConcertNotif(
            "Daft Punk",
            "2026-10-01",
            "AccorHotels Arena",
            "Paris",
            null,
            UUID.randomUUID().toString(),
            "daft punk",
            "ARTISTE",
            null,
            false);

    final String html =
        invoquerCorpsEmail("2 nouveaux concerts", List.of(c1, c2), "https://strapontin.exemple.fr");

    assertFalse(html.contains("border-top:2px solid #ddd"));
  }

  // Sans service d'envoi configuré, l'email n'est pas un canal joignable : ce n'est pas un
  // échec d'envoi, aucun avertissement répété à chaque cycle.
  @Test
  void executerDigest_resendAbsent_aucunAvertissementDEchec() {
    when(jdbc.queryForList(anyString(), anyMap())).thenReturn(List.of(ligneTest("u1")));
    when(configService.lireConfig("RESEND_API_KEY")).thenReturn(Optional.empty());
    lenient().when(configService.lireConfig("VAPID_PUBLIC_KEY")).thenReturn(Optional.empty());
    lenient().when(configService.lireConfig("VAPID_PRIVATE_KEY")).thenReturn(Optional.empty());
    final Logger logger = (Logger) LoggerFactory.getLogger(NotificationDigestService.class);
    final ListAppender<ILoggingEvent> evenements = new ListAppender<>();
    evenements.start();
    logger.addAppender(evenements);
    try {
      service.executerDigest("quotidien");
    } finally {
      logger.detachAppender(evenements);
    }

    assertEquals(
        List.of(),
        evenements.list.stream()
            .filter(e -> e.getLevel() == Level.WARN)
            .map(ILoggingEvent::getFormattedMessage)
            .toList());
  }

  // --- : marquage notification_envoyee_le uniquement si un canal a réellement réussi ---

  @Test
  void executerDigest_toutEchoue_neMarqueAucunConcertNotifie() {
    when(jdbc.queryForList(anyString(), anyMap())).thenReturn(List.of(ligneTest("u3")));
    when(configService.lireConfig("RESEND_API_KEY")).thenReturn(Optional.empty());
    when(configService.lireConfig("VAPID_PUBLIC_KEY")).thenReturn(Optional.empty());
    when(configService.lireConfig("VAPID_PRIVATE_KEY")).thenReturn(Optional.empty());

    service.executerDigest("quotidien");

    verify(jdbc, never())
        .update(contains("notification_envoyee_le"), any(SqlParameterSource.class));
  }

  // Resend/ClientWebPush n'étaient pas injectables (instanciation en dur dans
  // envoyerEmail/envoyerPush), rendant le chemin nominal de succès impossible à exercer.
  @Test
  void executerDigest_emailEnvoyeAvecSucces_marqueLeConcertNotifie() throws Exception {
    when(jdbc.queryForList(contains("FROM user_matches"), anyMap()))
        .thenReturn(List.of(ligneTest("u1")));
    when(configService.lireConfig("RESEND_API_KEY")).thenReturn(Optional.of("re_test123"));
    when(configService.lireConfig("CONTACT_EMAIL"))
        .thenReturn(Optional.of("contact@strapontin.fr"));
    when(configService.lireConfig("PUBLIC_BASE_URL"))
        .thenReturn(Optional.of("https://strapontin.fr"));
    when(configService.lireConfig("VAPID_PUBLIC_KEY")).thenReturn(Optional.empty());
    when(configService.lireConfig("VAPID_PRIVATE_KEY")).thenReturn(Optional.empty());
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenReturn(1);

    final Resend resendMock = mock(Resend.class);
    final Emails emailsMock = mock(Emails.class);
    when(resendMock.emails()).thenReturn(emailsMock);

    final NotificationDigestService serviceAvecFabriques =
        new NotificationDigestService(
            configService,
            jdbc,
            new ObjectMapper(),
            logsAdminWorker,
            gestionQuotaResendWorker,
            _ -> resendMock,
            (_, _, _) -> {
              throw new IllegalArgumentException("VAPID non configuré en test");
            });

    serviceAvecFabriques.executerDigest("quotidien");

    verify(emailsMock).send(any(CreateEmailOptions.class));
    verify(jdbc).update(contains("notification_envoyee_le"), any(SqlParameterSource.class));
  }

  // La règle du projet interdit toute donnée personnelle dans les journaux : le compte est
  // identifié par son identifiant, jamais par son adresse.
  @Test
  void executerDigest_emailEnvoye_leJournalIdentifieLeCompteSansSonAdresse() throws Exception {
    when(jdbc.queryForList(contains("FROM user_matches"), anyMap()))
        .thenReturn(List.of(ligneTest("u1")));
    when(configService.lireConfig("RESEND_API_KEY")).thenReturn(Optional.of("re_test123"));
    when(configService.lireConfig("CONTACT_EMAIL"))
        .thenReturn(Optional.of("contact@strapontin.fr"));
    when(configService.lireConfig("PUBLIC_BASE_URL"))
        .thenReturn(Optional.of("https://strapontin.fr"));
    when(configService.lireConfig("VAPID_PUBLIC_KEY")).thenReturn(Optional.empty());
    when(configService.lireConfig("VAPID_PRIVATE_KEY")).thenReturn(Optional.empty());
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenReturn(1);
    final Resend resendMock = mock(Resend.class);
    when(resendMock.emails()).thenReturn(mock(Emails.class));
    final NotificationDigestService serviceAvecFabriques =
        new NotificationDigestService(
            configService,
            jdbc,
            new ObjectMapper(),
            logsAdminWorker,
            gestionQuotaResendWorker,
            _ -> resendMock,
            (_, _, _) -> {
              throw new IllegalArgumentException("VAPID non configuré en test");
            });
    final Logger logger = (Logger) LoggerFactory.getLogger(NotificationEmailDigestService.class);
    final ListAppender<ILoggingEvent> evenements = new ListAppender<>();
    evenements.start();
    logger.addAppender(evenements);
    try {
      serviceAvecFabriques.executerDigest("quotidien");
    } finally {
      logger.detachAppender(evenements);
    }

    final List<String> messages =
        evenements.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    assertTrue(messages.stream().anyMatch(m -> m.contains("u1")));
    assertTrue(messages.stream().noneMatch(m -> m.contains("@")));
  }

  // quota Resend atteint — le canal email doit être ignoré sans jamais contacter la
  // fabrique Resend, comme le fait déjà l'absence de RESEND_API_KEY.
  @Test
  void executerDigest_quotaResendAtteint_ignoreLeCanalEmailSansContacterResend() {
    when(jdbc.queryForList(contains("FROM user_matches"), anyMap()))
        .thenReturn(List.of(ligneTest("u1")));
    when(configService.lireConfig("RESEND_API_KEY")).thenReturn(Optional.of("re_test123"));
    when(configService.lireConfig("VAPID_PUBLIC_KEY")).thenReturn(Optional.empty());
    when(configService.lireConfig("VAPID_PRIVATE_KEY")).thenReturn(Optional.empty());
    when(gestionQuotaResendWorker.reserverEnvoi()).thenReturn(false);

    service.executerDigest("quotidien");

    verify(jdbc, never())
        .update(contains("notification_envoyee_le"), any(SqlParameterSource.class));
  }

  private CreateEmailOptions emailEnvoyePourStatuts(final String... statuts) throws Exception {
    final List<Map<String, Object>> lignes = new java.util.ArrayList<>();
    for (final String statut : statuts) {
      final Map<String, Object> ligne = ligneTest("u1");
      ligne.put("statut", statut);
      lignes.add(ligne);
    }
    return emailEnvoye(lignes);
  }

  private CreateEmailOptions emailEnvoye(final List<Map<String, Object>> lignes) throws Exception {
    when(jdbc.queryForList(contains("FROM user_matches"), anyMap())).thenReturn(lignes);
    when(configService.lireConfig("RESEND_API_KEY")).thenReturn(Optional.of("re_test123"));
    when(configService.lireConfig("CONTACT_EMAIL"))
        .thenReturn(Optional.of("contact@strapontin.fr"));
    when(configService.lireConfig("PUBLIC_BASE_URL"))
        .thenReturn(Optional.of("https://strapontin.fr"));
    when(configService.lireConfig("VAPID_PUBLIC_KEY")).thenReturn(Optional.empty());
    when(configService.lireConfig("VAPID_PRIVATE_KEY")).thenReturn(Optional.empty());
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenReturn(1);
    final Resend resendMock = mock(Resend.class);
    final Emails emailsMock = mock(Emails.class);
    when(resendMock.emails()).thenReturn(emailsMock);
    final NotificationDigestService serviceAvecFabriques =
        new NotificationDigestService(
            configService,
            jdbc,
            new ObjectMapper(),
            logsAdminWorker,
            gestionQuotaResendWorker,
            _ -> resendMock,
            (_, _, _) -> {
              throw new IllegalArgumentException("VAPID non configuré en test");
            });

    serviceAvecFabriques.executerDigest("quotidien");

    final org.mockito.ArgumentCaptor<CreateEmailOptions> options =
        org.mockito.ArgumentCaptor.forClass(CreateEmailOptions.class);
    verify(emailsMock).send(options.capture());
    return options.getValue();
  }

  // Une annulation seule part dans un message qui ne parle que d'annulation.
  @Test
  void executerDigest_annulationConfirmee_envoieUnMessageDedie() throws Exception {
    final CreateEmailOptions options = emailEnvoyePourStatuts("cancelled");

    assertEquals("Annulation d'un concert de vos artistes", options.getSubject());
    assertTrue(options.getHtml().contains("Annulé"));
  }

  // Annulation et nouveau concert du même cycle : un seul message, annulations en premier.
  @Test
  void executerDigest_annulationEtNouveauConcert_unSeulMessageEnDeuxSections() throws Exception {
    final CreateEmailOptions options = emailEnvoyePourStatuts(null, "cancelled");

    assertEquals("1 annulation et 1 nouveau concert", options.getSubject());
    final String html = options.getHtml();
    assertTrue(html.indexOf("Annulations") < html.indexOf("Nouveaux concerts"));
    assertTrue(html.contains("Annulé"));
  }

  // Le signalement du dernier appareil retiré rejoint le digest du même cycle, une seule fois.
  @Test
  void executerDigest_canalPushPerdu_leSignalementRejointLeDigest() throws Exception {
    final Map<String, Object> ligne = ligneTest("u1");
    ligne.put("canal_perdu", true);
    ligne.put("cause_canal_perdu", "abonnement expiré");

    final CreateEmailOptions options = emailEnvoye(List.of(ligne));

    assertTrue(options.getHtml().contains("Votre compte"));
    assertTrue(options.getHtml().contains("abonnement expiré"));
    verify(jdbc).update(contains("avertissement_canal_perdu_le"), any(SqlParameterSource.class));
  }

  // Le signalement n'est marqué qu'une fois l'e-mail parti : sinon il ne serait jamais redit.
  @Test
  void executerDigest_canalPushPerduEmailNonParti_neMarquePasLeSignalement() {
    final Map<String, Object> ligne = ligneTest("u1");
    ligne.put("canal_perdu", true);
    when(jdbc.queryForList(contains("FROM user_matches"), anyMap())).thenReturn(List.of(ligne));
    when(configService.lireConfig("RESEND_API_KEY")).thenReturn(Optional.of("re_test123"));
    when(configService.lireConfig("VAPID_PUBLIC_KEY")).thenReturn(Optional.empty());
    when(configService.lireConfig("VAPID_PRIVATE_KEY")).thenReturn(Optional.empty());
    when(gestionQuotaResendWorker.reserverEnvoi()).thenReturn(false);

    service.executerDigest("quotidien");

    verify(jdbc, never())
        .update(contains("avertissement_canal_perdu_le"), any(SqlParameterSource.class));
  }

  @Test
  void executerDigest_canalPushEnOrdre_neContientAucuneSectionCompte() throws Exception {
    final CreateEmailOptions options = emailEnvoye(List.of(ligneTest("u1")));

    assertFalse(options.getHtml().contains("Votre compte"));
  }

  @Test
  void executerDigest_annulationIncertaine_leMessageDemandeConfirmation() throws Exception {
    final CreateEmailOptions options = emailEnvoyePourStatuts("cancelled_incertain");

    assertEquals("Annulation d'un concert de vos artistes : à confirmer", options.getSubject());
    assertTrue(options.getHtml().contains("Annulation probable"));
  }

  @Test
  void executerDigest_emailEnEchecPushLivre_retientLEmailAReprendre() throws Exception {
    when(jdbc.queryForList(contains("FROM user_matches"), anyMap()))
        .thenReturn(List.of(ligneTest("u2")));
    final Map<String, Object> abonnement = new HashMap<>();
    abonnement.put("id", 1);
    abonnement.put("endpoint", "https://fcm.googleapis.com/fcm/send/abonnement-xyz");
    // Vraie clé publique EC P-256 (non compressée, base64url) : Notification
    // parse p256dh, une valeur arbitraire lève avant send().
    abonnement.put(
        "p256dh",
        "BPKi4XnOYaPYQWcKZsUfMxTQZV0JyJA-zx65BGYqeHJ8KDlO2AL5lhoFUCXC1iFMUlTzt_sgos9GiYMxFEgCDQE");
    abonnement.put("auth", "RZIK8q0lRcIbLO9VyII_4Q");
    when(jdbc.queryForList(contains("SELECT id, endpoint"), anyMap()))
        .thenReturn(List.of(abonnement));
    when(configService.lireConfig("RESEND_API_KEY")).thenReturn(Optional.of("re_test123"));
    when(configService.lireConfig("VAPID_PUBLIC_KEY")).thenReturn(Optional.of("cle-publique"));
    when(configService.lireConfig("VAPID_PRIVATE_KEY")).thenReturn(Optional.of("cle-privee"));
    when(configService.lireConfig("PUBLIC_BASE_URL"))
        .thenReturn(Optional.of("https://strapontin.fr"));
    when(configService.lireConfig("CONTACT_EMAIL"))
        .thenReturn(Optional.of("contact@strapontin.fr"));
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenReturn(1);
    when(jdbc.update(contains("echecs_consecutifs = 0"), anyMap())).thenReturn(1);

    final ClientWebPush pushServiceMock = mock(ClientWebPush.class);
    when(pushServiceMock.envoyer(any(), any(), any(), any()))
        .thenReturn(new ClientWebPush.Reponse(201, ""));

    final NotificationDigestService serviceAvecFabriques =
        new NotificationDigestService(
            configService,
            jdbc,
            new ObjectMapper(),
            logsAdminWorker,
            gestionQuotaResendWorker,
            new NotificationDigestService.Fabriques(
                _ -> {
                  throw new IllegalStateException("panne Resend");
                },
                (_, _, _) -> pushServiceMock,
                HORLOGE_JOURNEE));

    serviceAvecFabriques.executerDigest("quotidien");

    verify(jdbc).update(contains("SET canal_a_reprendre = :canal"), any(SqlParameterSource.class));
  }

  @Test
  void executerDigest_pushEnvoyeAvecSucces_marqueLeConcertNotifie() throws Exception {
    when(jdbc.queryForList(contains("FROM user_matches"), anyMap()))
        .thenReturn(List.of(ligneTest("u2")));
    final Map<String, Object> abonnement = new HashMap<>();
    abonnement.put("id", 1);
    abonnement.put("endpoint", "https://fcm.googleapis.com/fcm/send/abonnement-xyz");
    // Vraie clé publique EC P-256 (non compressée, base64url) : Notification
    // parse p256dh, une valeur arbitraire lève avant send().
    abonnement.put(
        "p256dh",
        "BPKi4XnOYaPYQWcKZsUfMxTQZV0JyJA-zx65BGYqeHJ8KDlO2AL5lhoFUCXC1iFMUlTzt_sgos9GiYMxFEgCDQE");
    abonnement.put("auth", "RZIK8q0lRcIbLO9VyII_4Q");
    when(jdbc.queryForList(contains("SELECT id, endpoint"), anyMap()))
        .thenReturn(List.of(abonnement));
    when(configService.lireConfig("RESEND_API_KEY")).thenReturn(Optional.empty());
    when(configService.lireConfig("VAPID_PUBLIC_KEY")).thenReturn(Optional.of("cle-publique"));
    when(configService.lireConfig("VAPID_PRIVATE_KEY")).thenReturn(Optional.of("cle-privee"));
    when(configService.lireConfig("PUBLIC_BASE_URL"))
        .thenReturn(Optional.of("https://strapontin.fr"));
    when(configService.lireConfig("CONTACT_EMAIL"))
        .thenReturn(Optional.of("contact@strapontin.fr"));
    when(jdbc.update(anyString(), any(SqlParameterSource.class))).thenReturn(1);
    when(jdbc.update(contains("echecs_consecutifs = 0"), anyMap())).thenReturn(1);

    final ClientWebPush pushServiceMock = mock(ClientWebPush.class);
    when(pushServiceMock.envoyer(any(), any(), any(), any()))
        .thenReturn(new ClientWebPush.Reponse(201, ""));

    final NotificationDigestService serviceAvecFabriques =
        new NotificationDigestService(
            configService,
            jdbc,
            new ObjectMapper(),
            logsAdminWorker,
            gestionQuotaResendWorker,
            new NotificationDigestService.Fabriques(
                _ -> {
                  throw new IllegalStateException("Resend non configuré en test");
                },
                (_, _, _) -> pushServiceMock,
                HORLOGE_JOURNEE));

    serviceAvecFabriques.executerDigest("quotidien");

    verify(pushServiceMock).envoyer(any(), any(), any(), any());
    verify(jdbc).update(contains("notification_envoyee_le"), any(SqlParameterSource.class));
  }

  // « Jamais » coupe aussi le push : seul l'email était coupé, contrairement à l'interface.
  @Test
  void executerDigest_frequenceJamais_nEnvoieAucunPush() throws Exception {
    final Map<String, Object> ligne = ligneTest("u3");
    ligne.put("frequence_notifications", "jamais");
    when(jdbc.queryForList(contains("FROM user_matches"), anyMap())).thenReturn(List.of(ligne));
    // Push configuré et appareil abonné : lus seulement si un canal est actif.
    final Map<String, Object> abonnement = new HashMap<>();
    abonnement.put("id", 1);
    abonnement.put("endpoint", "https://fcm.googleapis.com/fcm/send/abonnement-jamais");
    abonnement.put(
        "p256dh",
        "BPKi4XnOYaPYQWcKZsUfMxTQZV0JyJA-zx65BGYqeHJ8KDlO2AL5lhoFUCXC1iFMUlTzt_sgos9GiYMxFEgCDQE");
    abonnement.put("auth", "RZIK8q0lRcIbLO9VyII_4Q");
    lenient()
        .when(jdbc.queryForList(contains("SELECT id, endpoint"), anyMap()))
        .thenReturn(List.of(abonnement));
    lenient()
        .when(configService.lireConfig("PUBLIC_BASE_URL"))
        .thenReturn(Optional.of("https://strapontin.fr"));
    lenient().when(configService.lireConfig("RESEND_API_KEY")).thenReturn(Optional.empty());
    lenient()
        .when(configService.lireConfig("VAPID_PUBLIC_KEY"))
        .thenReturn(Optional.of("cle-publique"));
    lenient()
        .when(configService.lireConfig("VAPID_PRIVATE_KEY"))
        .thenReturn(Optional.of("cle-privee"));
    final ClientWebPush pushServiceMock = mock(ClientWebPush.class);

    new NotificationDigestService(
            configService,
            jdbc,
            new ObjectMapper(),
            logsAdminWorker,
            gestionQuotaResendWorker,
            new NotificationDigestService.Fabriques(
                _ -> {
                  throw new IllegalStateException("Resend non configuré en test");
                },
                (_, _, _) -> pushServiceMock,
                HORLOGE_JOURNEE))
        .executerDigest("quotidien");

    verify(pushServiceMock, never()).envoyer(any(), any(), any(), any());
  }

  private static Map<String, Object> ligneTest(final String userId) {
    final Map<String, Object> ligne = new HashMap<>();
    ligne.put("user_id", userId);
    ligne.put("email", userId + "@test.fr");
    ligne.put("concert_id", UUID.randomUUID().toString());
    ligne.put("artiste", "Artiste Test");
    ligne.put("date", "2026-09-15");
    ligne.put("salle", "Salle Test");
    ligne.put("ville", "Paris");
    ligne.put("url", null);
    ligne.put("artiste_norm", "artiste test");
    ligne.put("source", "ARTISTE");
    ligne.put("notif_artistes", true);
    ligne.put("notif_salles", false);
    ligne.put("notif_artistes_push", true);
    ligne.put("notif_salles_push", false);
    return ligne;
  }

  private static String invoquerPayloadPush(
      final List<NotificationDigestService.ConcertNotif> concerts, final String baseUrl)
      throws Exception {
    final Method m =
        NotificationPushDigestService.class.getDeclaredMethod(
            "construirePayloadPush", List.class, String.class);
    m.setAccessible(true);
    return (String) m.invoke(null, concerts, baseUrl);
  }

  private static String invoquerCorpsEmail(
      final String sujet,
      final List<NotificationDigestService.ConcertNotif> concerts,
      final String baseUrl)
      throws Exception {
    return EmailDigestTemplate.construireCorpsEmail(sujet, concerts, baseUrl, null);
  }

  @Test
  void etiquetteStatut_statutNotable_retourneLeLibelle() {
    assertEquals("Prévente", CompositionMessage.etiquetteStatut("presale"));
    assertEquals("Date reportée", CompositionMessage.etiquetteStatut("rescheduled"));
    assertEquals("Annulé", CompositionMessage.etiquetteStatut("cancelled"));
    assertEquals(
        "Annulation probable, à confirmer",
        CompositionMessage.etiquetteStatut("cancelled_incertain"));
    assertEquals("", CompositionMessage.etiquetteStatut("onsale"));
    assertEquals("", CompositionMessage.etiquetteStatut(null));
  }

  @Test
  void construirePayloadPush_beaucoupDeConcerts_resteSousLaTailleAdmise() throws Exception {
    final var concerts =
        java.util.stream.IntStream.range(0, 200)
            .mapToObj(i ->
                new NotificationDigestService.ConcertNotif(
                    "Artiste numéro " + i,
                    "2026-09-15",
                    "Salle des fêtes municipale",
                    "Paris",
                    null,
                    UUID.randomUUID().toString(),
                    "artiste " + i,
                    "ARTISTE",
                    null,
                    false))
            .toList();

    final String payload = invoquerPayloadPush(concerts, "https://strapontin.exemple.fr");

    assertTrue(payload.getBytes(java.nio.charset.StandardCharsets.UTF_8).length < 3000, payload);
    assertTrue(payload.contains("et 190 autres"), payload);
  }
}
