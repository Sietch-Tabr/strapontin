/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fr.strapontin.web.ErreurMetier;
import fr.strapontin.web.admin.LogAdminService;
import fr.strapontin.web.utilisateur.ReauthentificationCompte;
import fr.strapontin.web.utilisateur.UserController;
import jakarta.servlet.http.HttpSession;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;

/**
 * Tests unitaires de {@link TotpEnrollmentController}.
 *
 * @since 2.6.6
 * @author Kwaite
 */
@ExtendWith(MockitoExtension.class)
class TotpEnrollmentControllerTest {

  private static final String SESSION_TOTP_SETUP = "TOTP_SECRET_SETUP";

  @Mock private TotpService totpService;
  @Mock private UserController userController;
  @Mock private LogAdminService logAdminService;
  @Mock private ReauthentificationCompte reauthentification;
  @Mock private HttpSession session;

  private TotpEnrollmentController controller;
  private Authentication auth;

  @BeforeEach
  void setUp() {
    controller =
        new TotpEnrollmentController(
            totpService, userController, logAdminService, reauthentification);
    auth = mock(Authentication.class);
  }

  private void stubPrincipal() {
    final UtilisateurDetails ud =
        new UtilisateurDetails("user-1", "kwaite", "k@test.fr", "", "user", false, false, false);
    when(auth.getPrincipal()).thenReturn(ud);
  }

  @Test
  void setup_secretDejaEnSession_reutiliseLeMemeSecret() {
    stubPrincipal();
    when(session.getAttribute(SESSION_TOTP_SETUP)).thenReturn("SECRETEXISTANT");
    when(totpService.genererUriOtpAuth("SECRETEXISTANT", "kwaite")).thenReturn("otpauth://uri");
    when(totpService.genererQrCodeSvg("otpauth://uri")).thenReturn("<svg/>");

    final ResponseEntity<Map<String, Object>> rep = controller.setup(session, auth);

    assertEquals("SECRETEXISTANT", rep.getBody().get("totpSecret"));
    verify(totpService, never()).genererSecret();
    verify(session, never()).setAttribute(eq(SESSION_TOTP_SETUP), anyString());
  }

  @Test
  void setup_aucunSecretEnSession_enGenereUnNouveauEtLeStocke() {
    stubPrincipal();
    when(session.getAttribute(SESSION_TOTP_SETUP)).thenReturn(null);
    when(totpService.genererSecret()).thenReturn("NOUVEAUSECRET");
    when(totpService.genererUriOtpAuth("NOUVEAUSECRET", "kwaite")).thenReturn("otpauth://uri");
    when(totpService.genererQrCodeSvg("otpauth://uri")).thenReturn("<svg/>");

    final ResponseEntity<Map<String, Object>> rep = controller.setup(session, auth);

    assertEquals("NOUVEAUSECRET", rep.getBody().get("totpSecret"));
    verify(session).setAttribute(SESSION_TOTP_SETUP, "NOUVEAUSECRET");
  }

  @Test
  void setup_totpDejaActif_retourne409SansGenererDeSecret() {
    stubPrincipal();
    when(userController.deuxFacteursActif("user-1")).thenReturn(true);

    final ResponseEntity<Map<String, Object>> rep = controller.setup(session, auth);

    assertEquals(HttpStatus.CONFLICT, rep.getStatusCode());
    verify(totpService, never()).genererSecret();
    verify(session, never()).setAttribute(anyString(), org.mockito.ArgumentMatchers.any());
  }

  @Test
  void confirmer_totpDejaActif_retourne409EtNeRemplacePasLeSecret() {
    stubPrincipal();
    when(userController.deuxFacteursActif("user-1")).thenReturn(true);

    final ResponseEntity<Map<String, Object>> rep =
        controller.confirmer(new TotpActivationRequest("123456", "mot-de-passe"), session, auth);

    assertEquals(HttpStatus.CONFLICT, rep.getStatusCode());
    verify(userController, never()).activerTotp(anyString(), anyString());
  }

  @Test
  void confirmer_sessionExpiree_retourne400() {
    stubPrincipal();
    when(session.getAttribute(SESSION_TOTP_SETUP)).thenReturn(null);

    final ResponseEntity<Map<String, Object>> rep =
        controller.confirmer(new TotpActivationRequest("123456", "mot-de-passe"), session, auth);

    assertEquals(HttpStatus.BAD_REQUEST, rep.getStatusCode());
    verify(userController, never()).activerTotp(anyString(), anyString());
  }

  @Test
  void confirmer_codeIncorrect_retourne400() {
    stubPrincipal();
    when(session.getAttribute(SESSION_TOTP_SETUP)).thenReturn("SECRET");
    when(totpService.verifierCode("SECRET", "000000")).thenReturn(false);

    final ResponseEntity<Map<String, Object>> rep =
        controller.confirmer(new TotpActivationRequest("000000", "mot-de-passe"), session, auth);

    assertEquals(HttpStatus.BAD_REQUEST, rep.getStatusCode());
    verify(userController, never()).activerTotp(anyString(), anyString());
  }

  @Test
  void confirmer_motDePasseRefuse_neActivePasLeTotp() {
    stubPrincipal();
    when(session.getAttribute(SESSION_TOTP_SETUP)).thenReturn("SECRET");
    doThrow(new ErreurMetier("Mot de passe ou code incorrect.", 422))
        .when(reauthentification)
        .exiger(any(), eq("faux"), isNull());

    final TotpActivationRequest corps = new TotpActivationRequest("123456", "faux");

    assertThrows(ErreurMetier.class, () -> controller.confirmer(corps, session, auth));
    verify(userController, never()).activerTotp(anyString(), anyString());
    verify(session, never()).removeAttribute(SESSION_TOTP_SETUP);
  }

  @Test
  void confirmer_codeCorrect_activeLeTotpEtPurgeLaSession() {
    stubPrincipal();
    when(session.getAttribute(SESSION_TOTP_SETUP)).thenReturn("SECRET");
    when(totpService.verifierCode("SECRET", "123456")).thenReturn(true);

    final ResponseEntity<Map<String, Object>> rep =
        controller.confirmer(new TotpActivationRequest("123456", "mot-de-passe"), session, auth);

    assertEquals(HttpStatus.OK, rep.getStatusCode());
    verify(userController).activerTotp("user-1", "SECRET");
    verify(session).removeAttribute(SESSION_TOTP_SETUP);
    verify(logAdminService)
        .logAdmin(eq("info"), eq("web"), anyString(), org.mockito.ArgumentMatchers.anyMap());
  }

  @Test
  void desactiver_totpNonActive_secretNullEtCodeRefuse_retourne400() {
    stubPrincipal();
    when(userController.lireSecretTotp("user-1")).thenReturn(null);
    when(totpService.verifierCode(null, "123456")).thenReturn(false);

    final ResponseEntity<Map<String, Object>> rep =
        controller.desactiver(new TotpChallengeRequest("123456"), auth);

    assertEquals(HttpStatus.BAD_REQUEST, rep.getStatusCode());
    verify(userController, never()).desactiverTotp(anyString());
  }

  @Test
  void desactiver_codeCorrect_desactiveLeTotp() {
    stubPrincipal();
    when(userController.lireSecretTotp("user-1")).thenReturn("SECRET");
    when(totpService.verifierCode("SECRET", "123456")).thenReturn(true);

    final ResponseEntity<Map<String, Object>> rep =
        controller.desactiver(new TotpChallengeRequest("123456"), auth);

    assertEquals(HttpStatus.OK, rep.getStatusCode());
    verify(userController).desactiverTotp("user-1");
  }

  @Test
  void desactiver_cinqCodesIncorrects_bloqueEtJournaliseUneFois() {
    stubPrincipal();
    when(userController.lireSecretTotp("user-1")).thenReturn("SECRET");
    when(totpService.verifierCode("SECRET", "000000")).thenReturn(false);

    for (int i = 0; i < 5; i++) {
      assertEquals(
          HttpStatus.BAD_REQUEST,
          controller.desactiver(new TotpChallengeRequest("000000"), auth).getStatusCode());
    }
    final ResponseEntity<Map<String, Object>> sixieme =
        controller.desactiver(new TotpChallengeRequest("000000"), auth);

    assertEquals(HttpStatus.TOO_MANY_REQUESTS, sixieme.getStatusCode());
    verify(logAdminService, times(1))
        .logAdmin(eq("warn"), eq("auth"), anyString(), org.mockito.ArgumentMatchers.anyMap());
    verify(totpService, times(5)).verifierCode("SECRET", "000000");
    verify(userController, never()).desactiverTotp(anyString());
  }

  @Test
  void desactiver_codeCorrectApresQuelquesEchecs_remetLeCompteurAZero() {
    stubPrincipal();
    when(userController.lireSecretTotp("user-1")).thenReturn("SECRET");
    when(totpService.verifierCode("SECRET", "000000")).thenReturn(false);
    when(totpService.verifierCode("SECRET", "123456")).thenReturn(true);
    for (int i = 0; i < 4; i++) {
      controller.desactiver(new TotpChallengeRequest("000000"), auth);
    }
    controller.desactiver(new TotpChallengeRequest("123456"), auth);

    for (int i = 0; i < 4; i++) {
      assertEquals(
          HttpStatus.BAD_REQUEST,
          controller.desactiver(new TotpChallengeRequest("000000"), auth).getStatusCode());
    }
  }
}
