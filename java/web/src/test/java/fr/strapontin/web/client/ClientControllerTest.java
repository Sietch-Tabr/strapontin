/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fr.strapontin.web.admin.LogAdminService;
import fr.strapontin.web.securite.UtilisateurDetails;
import jakarta.servlet.http.HttpServletRequest;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

/**
 * Tests unitaires pour {@link ClientController} (plafonnement des clés meta, limitation de
 * débit et dédoublonnage par utilisateur).
 *
 * @since 2.7.0
 * @author Kwaite
 */
class ClientControllerTest {

  private LogAdminService logAdminService;
  private HttpServletRequest request;
  private ClientController controller;

  @BeforeEach
  void setUp() {
    logAdminService = mock(LogAdminService.class);
    request = mock(HttpServletRequest.class);
    controller = new ClientController(logAdminService);
  }

  private static Authentication utilisateur() {
    final UtilisateurDetails details =
        new UtilisateurDetails(
            "u-1", "alice", "alice@test.fr", "x", "ROLE_USER", false, false, false);
    return new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities());
  }

  @Test
  void signalerErreur_messageBlanc_retourne400() {
    final var reponse = controller.signalerErreur(Map.of("message", "  "), utilisateur(), request);

    assertEquals(400, reponse.getStatusCode().value());
  }

  @Test
  void signalerErreur_messageValide_retourne201EtLogue() {
    final var reponse =
        controller.signalerErreur(Map.of("message", "erreur JS"), utilisateur(), request);

    assertEquals(201, reponse.getStatusCode().value());
    verify(logAdminService).logAdmin(anyString(), anyString(), anyString(), anyMap());
  }

  @Test
  @SuppressWarnings("unchecked")
  void signalerErreur_pageAvecJeton_journaliseeSansRequete() {
    controller.signalerErreur(
        Map.of("message", "erreur JS", "page", "/reset-password?token=abc#x"),
        utilisateur(),
        request);

    final ArgumentCaptor<Map<String, Object>> meta = ArgumentCaptor.forClass(Map.class);
    verify(logAdminService).logAdmin(anyString(), anyString(), anyString(), meta.capture());
    assertEquals("/reset-password", meta.getValue().get("page"));
  }

  @Test
  @SuppressWarnings("unchecked")
  void signalerErreur_messageEtAgentAvecRetourALaLigne_sontNeutralises() {
    when(request.getHeader("User-Agent")).thenReturn("agent\r\nINFO faux");
    final Map<String, Object> corps = new HashMap<>();
    corps.put("message", "erreur\nINFO faux");

    controller.signalerErreur(corps, utilisateur(), request);

    final ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
    final ArgumentCaptor<Map<String, Object>> meta = ArgumentCaptor.forClass(Map.class);
    verify(logAdminService).logAdmin(anyString(), anyString(), message.capture(), meta.capture());
    assertEquals("[js-error] erreur INFO faux", message.getValue());
    assertEquals("agent  INFO faux", meta.getValue().get("userAgent"));
  }

  @Test
  @SuppressWarnings("unchecked")
  void signalerErreur_urlAvecJeton_neConserveQueLeChemin() {
    final Map<String, Object> corps = new HashMap<>();
    corps.put("message", "erreur JS");
    corps.put("url", "https://strapontin.kwaite.fr/reset-password?token=secret123#haut");

    controller.signalerErreur(corps, utilisateur(), request);

    final ArgumentCaptor<Map<String, Object>> meta = ArgumentCaptor.forClass(Map.class);
    verify(logAdminService).logAdmin(anyString(), anyString(), anyString(), meta.capture());
    assertEquals("https://strapontin.kwaite.fr/reset-password", meta.getValue().get("url"));
  }

  @Test
  @SuppressWarnings("unchecked")
  void signalerErreur_erreurMasqueeParLeNavigateur_estJournaliseeEnWarnSansAlerte() {
    final Map<String, Object> corps = new HashMap<>();
    corps.put("message", "Script error.");
    corps.put("type", "js-error");
    corps.put("masquee", true);
    corps.put("page", "/decouverte");

    controller.signalerErreur(corps, utilisateur(), request);

    final ArgumentCaptor<Map<String, Object>> meta = ArgumentCaptor.forClass(Map.class);
    verify(logAdminService).logAdmin(eq("warn"), eq("client-js"), anyString(), meta.capture());
    assertEquals("/decouverte", meta.getValue().get("page"));
  }

  @Test
  void signalerErreur_erreurLocalisable_resteEnErreur() {
    controller.signalerErreur(
        Map.of("message", "Boom", "type", "js-error"), utilisateur(), request);

    verify(logAdminService).logAdmin(eq("error"), eq("client-js"), anyString(), anyMap());
  }

  @Test
  @SuppressWarnings("unchecked")
  void signalerErreur_plusDeVingtClesMeta_neConserveQueLePlafond() {
    final Map<String, Object> corps = new HashMap<>();
    corps.put("message", "erreur JS");
    for (int i = 0; i < 50; i++) {
      corps.put("cle" + i, "valeur" + i);
    }

    controller.signalerErreur(corps, utilisateur(), request);

    final ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
    verify(logAdminService).logAdmin(anyString(), anyString(), anyString(), captor.capture());
    // url et userAgent sont déjà présents : le plafond est atteint exactement.
    assertEquals(20, captor.getValue().size());
  }

  // une clé meta arbitraire de plusieurs Mo permettait sinon de faire grossir sans borne une
  // ligne logs_admin (jsonb), contrairement à message/url/userAgent déjà tronqués.
  @Test
  @SuppressWarnings("unchecked")
  void signalerErreur_cleMetaTropLongue_estTronquee() {
    final Map<String, Object> corps = new HashMap<>();
    corps.put("message", "erreur JS");
    corps.put("cleArbitraire", "x".repeat(10_000));

    controller.signalerErreur(corps, utilisateur(), request);

    final ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
    verify(logAdminService).logAdmin(anyString(), anyString(), anyString(), captor.capture());
    assertEquals(500, ((String) captor.getValue().get("cleArbitraire")).length());
  }

  // La pile d'appel garde plus de place que les autres champs : elle localise l'erreur.
  @Test
  @SuppressWarnings("unchecked")
  void signalerErreur_pileDAppel_estGardeeJusqua2000Caracteres() {
    final Map<String, Object> corps = new HashMap<>();
    corps.put("message", "erreur JS");
    corps.put("pile", "p".repeat(5_000));

    controller.signalerErreur(corps, utilisateur(), request);

    final ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
    verify(logAdminService).logAdmin(anyString(), anyString(), anyString(), captor.capture());
    assertEquals(2000, ((String) captor.getValue().get("pile")).length());
  }

  @Test
  void signalerErreur_memeMessageRepete_nEstJournaliseQuUneFois() {
    for (int i = 0; i < 5; i++) {
      assertEquals(
          201,
          controller
              .signalerErreur(Map.of("message", "boucle"), utilisateur(), request)
              .getStatusCode()
              .value());
    }

    verify(logAdminService, times(1)).logAdmin(anyString(), anyString(), anyString(), anyMap());
  }

  @Test
  void signalerErreur_auDelaDuPlafondHoraire_retourne429SansJournaliser() {
    for (int i = 0; i < ClientController.MAX_ERREURS_PAR_HEURE; i++) {
      controller.signalerErreur(Map.of("message", "erreur " + i), utilisateur(), request);
    }

    final var reponse =
        controller.signalerErreur(Map.of("message", "une de trop"), utilisateur(), request);

    assertEquals(429, reponse.getStatusCode().value());
    verify(logAdminService, times(ClientController.MAX_ERREURS_PAR_HEURE))
        .logAdmin(anyString(), anyString(), anyString(), anyMap());
  }

  @Test
  @SuppressWarnings("unchecked")
  void signalerErreur_sansSession_journaliseEnWarnAvecSonContexte() {
    when(request.getRemoteAddr()).thenReturn("192.0.2.10");
    final Map<String, Object> corps =
        Map.of("message", "Erreur à la connexion", "url", "https://exemple.test/login?jeton=abc");

    final var reponse = controller.signalerErreur(corps, null, request);

    assertEquals(201, reponse.getStatusCode().value());
    final ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
    verify(logAdminService)
        .logAdmin(
            eq("warn"), eq("client-js"), eq("[js-error] Erreur à la connexion"), captor.capture());
    assertEquals("https://exemple.test/login", captor.getValue().get("url"));
    assertEquals(true, captor.getValue().get("sansSession"));
  }

  @Test
  void signalerErreur_sansSessionAuDelaDuPlafondCommun_retourne429EtTraceLaPerteUneFois() {
    for (int i = 0; i < PlafondErreursAnonymes.MAX_PAR_HEURE; i++) {
      when(request.getRemoteAddr()).thenReturn("192.0.2." + i);
      assertEquals(
          201,
          controller
              .signalerErreur(Map.of("message", "erreur " + i), null, request)
              .getStatusCode()
              .value());
    }

    for (int i = 0; i < 3; i++) {
      when(request.getRemoteAddr()).thenReturn("198.51.100." + i);
      final var reponse =
          controller.signalerErreur(Map.of("message", "en trop " + i), null, request);
      assertEquals(429, reponse.getStatusCode().value());
    }

    verify(logAdminService, times(1))
        .logAdmin(eq("warn"), eq("client-js"), contains("Plafond"), anyMap());
    assertTrue(PlafondErreursAnonymes.MAX_PAR_HEURE > ClientController.MAX_ERREURS_PAR_HEURE);
  }

  @Test
  void signalerErreur_sansSessionMemeAdresseAuDelaDuPlafondIndividuel_retourne429() {
    when(request.getRemoteAddr()).thenReturn("192.0.2.77");
    for (int i = 0; i < ClientController.MAX_ERREURS_PAR_HEURE; i++) {
      controller.signalerErreur(Map.of("message", "erreur " + i), null, request);
    }

    final var reponse = controller.signalerErreur(Map.of("message", "une de trop"), null, request);

    assertEquals(429, reponse.getStatusCode().value());
  }
}
