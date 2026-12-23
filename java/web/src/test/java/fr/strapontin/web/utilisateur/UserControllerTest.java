/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.utilisateur;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.*;

import fr.strapontin.web.ErreurMetier;
import fr.strapontin.web.admin.LogAdminService;
import fr.strapontin.web.securite.EssaisMotDePasse;
import fr.strapontin.web.securite.SessionsCompte;
import fr.strapontin.web.securite.UtilisateurDetails;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;

/**
 * Tests unitaires de {@link UserController}.
 *
 * <p>Couvre la garde "dernier admin" sur la suppression de compte et la révocation multi-sessions
 * au changement de mot de passe.
 *
 * @since 2.2.6
 *
 * @author Kwaite
 */
@ExtendWith(MockitoExtension.class)
class UserControllerTest {

  @Mock private UtilisateurRepository utilisateurRepository;
  @Mock private PasswordEncoder passwordEncoder;
  @Mock private HttpServletRequest httpRequest;
  @Mock private FindByIndexNameSessionRepository<Session> sessionRepository;
  @Mock private LogAdminService logAdminService;
  @Mock private SessionsCompte sessionsCompte;
  @Mock private ReauthentificationCompte reauthentification;

  private UserController controller;

  @BeforeEach
  void setUp() {
    controller =
        new UserController(
            utilisateurRepository,
            passwordEncoder,
            sessionRepository,
            logAdminService,
            sessionsCompte,
            reauthentification,
            new EssaisMotDePasse());
  }

  private Authentication authPour(final String userId, final String role) {
    final UtilisateurDetails ud =
        new UtilisateurDetails(userId, "login", "test@test.fr", "", role, false, false, false);
    final Authentication auth = mock(Authentication.class);
    when(auth.getPrincipal()).thenReturn(ud);
    return auth;
  }

  @Test
  void supprimerCompte_adminSeulSurInstance_retourne409() {
    when(utilisateurRepository.supprimerSaufDernierAdmin("admin-1")).thenReturn(false);

    final ResponseEntity<?> rep =
        controller.supprimerCompte(
            new RequeteSuppressionCompte("mdp", null), authPour("admin-1", "admin"), httpRequest);

    assertEquals(HttpStatus.CONFLICT, rep.getStatusCode());
    assertNotNull(rep.getBody());
    assertTrue(((Map<?, ?>) rep.getBody()).containsKey("erreur"));
    verify(sessionsCompte, never()).supprimerToutes(any());
  }

  @Test
  void supprimerCompte_adminAvecAutreAdmin_retourne204() {
    when(utilisateurRepository.supprimerSaufDernierAdmin("admin-1")).thenReturn(true);

    final ResponseEntity<?> rep =
        controller.supprimerCompte(
            new RequeteSuppressionCompte("mdp", null), authPour("admin-1", "admin"), httpRequest);

    assertEquals(HttpStatus.NO_CONTENT, rep.getStatusCode());
    verify(utilisateurRepository).supprimerSaufDernierAdmin("admin-1");
  }

  @Test
  void supprimerCompte_utilisateurSimple_retourne204() {
    when(utilisateurRepository.supprimerSaufDernierAdmin("user-1")).thenReturn(true);

    final ResponseEntity<?> rep =
        controller.supprimerCompte(
            new RequeteSuppressionCompte("mdp", null), authPour("user-1", "user"), httpRequest);

    assertEquals(HttpStatus.NO_CONTENT, rep.getStatusCode());
    verify(reauthentification).exiger(any(UtilisateurDetails.class), eq("mdp"), isNull());
    verify(utilisateurRepository).supprimerSaufDernierAdmin("user-1");
    verify(sessionsCompte).supprimerToutes("login");
  }

  @Test
  void supprimerCompte_reauthentificationRefusee_neSupprimeRien() {
    final Authentication auth = authPour("user-1", "user");
    doThrow(new ErreurMetier("Mot de passe ou code incorrect.", 422))
        .when(reauthentification)
        .exiger(any(UtilisateurDetails.class), eq("faux"), isNull());

    assertThrows(
        ErreurMetier.class,
        () ->
            controller.supprimerCompte(
                new RequeteSuppressionCompte("faux", null), auth, httpRequest));

    verify(utilisateurRepository, never()).supprimerSaufDernierAdmin(any());
    verify(sessionsCompte, never()).supprimerToutes(any());
  }

  @Test
  void majIdentifiant_reauthentificationRefusee_neChangeRien() {
    final Authentication auth = authPour("user-1", "user");
    doThrow(new ErreurMetier("Mot de passe ou code incorrect.", 422))
        .when(reauthentification)
        .exiger(any(UtilisateurDetails.class), eq("faux"), isNull());

    assertThrows(
        ErreurMetier.class,
        () ->
            controller.majIdentifiant(
                new RequeteIdentifiant("bob", "faux", null), auth, httpRequest));

    verify(utilisateurRepository, never()).majIdentifiant(anyString(), anyString());
  }

  @Test
  void supprimerCompte_apresChangementDIdentifiant_supprimeLesSessionsSousLIdentifiantCourant() {
    when(utilisateurRepository.lireIdentifiant("user-1")).thenReturn("nouveau");
    when(utilisateurRepository.supprimerSaufDernierAdmin("user-1")).thenReturn(true);

    controller.supprimerCompte(
        new RequeteSuppressionCompte("mdp", null), authPour("user-1", "user"), httpRequest);

    verify(sessionsCompte).supprimerToutes("nouveau");
    verify(sessionsCompte, never()).supprimerToutes("login");
  }

  @Test
  void changerMotDePasse_apresChangementDIdentifiant_revoqueLesSessionsSousLIdentifiantCourant() {
    when(passwordEncoder.matches("actuel12345678", "")).thenReturn(true);
    when(passwordEncoder.encode("nouveau123456789")).thenReturn("hash-nouveau");
    when(utilisateurRepository.lireIdentifiant("user-1")).thenReturn("nouveau");
    final Session autreAppareil = mock(Session.class);
    when(sessionRepository.findByPrincipalName("nouveau"))
        .thenReturn(Map.of("id-a", autreAppareil));

    controller.changerMotDePasse(
        new RequeteMotDePasse("actuel12345678", "nouveau123456789"), authPour("user-1", "user"));

    verify(sessionRepository).deleteById("id-a");
  }

  /**
   * le changement de mot de passe révoque toutes les sessions de l'utilisateur (pas
   * seulement celle de la requête en cours) — sinon une session compromise sur un autre appareil
   * survit jusqu'à expiration naturelle malgré le changement de mot de passe.
   */
  @Test
  void changerMotDePasse_motDePasseActuelCorrect_revoqueToutesLesSessions() {
    when(passwordEncoder.matches("actuel12345678", "")).thenReturn(true);
    when(passwordEncoder.encode("nouveau123456789")).thenReturn("hash-nouveau");
    final Session sessionA = mock(Session.class);
    final Session sessionB = mock(Session.class);
    when(sessionRepository.findByPrincipalName("login"))
        .thenReturn(Map.of("id-a", sessionA, "id-b", sessionB));

    final RequeteMotDePasse requete = new RequeteMotDePasse("actuel12345678", "nouveau123456789");
    final ResponseEntity<Map<String, Object>> rep =
        controller.changerMotDePasse(requete, authPour("user-1", "user"));

    assertEquals(HttpStatus.OK, rep.getStatusCode());
    verify(utilisateurRepository).changerMotDePasse(eq("user-1"), anyString());
    verify(sessionRepository).deleteById("id-a");
    verify(sessionRepository).deleteById("id-b");
  }

  // Un point ou un tiret est autorisé par RequeteIdentifiant : aucun second contrôle
  // plus strict ne doit le rejeter.
  @Test
  void majIdentifiant_avecPointEtTiret_neRejettePasEtDelegueAuRepository() {
    final RequeteIdentifiant requete = new RequeteIdentifiant("jean.dupont-2", "mdp", null);

    final ResponseEntity<Map<String, Object>> rep =
        controller.majIdentifiant(requete, authPour("user-1", "user"), httpRequest);

    assertEquals(HttpStatus.OK, rep.getStatusCode());
    verify(reauthentification).exiger(any(UtilisateurDetails.class), eq("mdp"), isNull());
    verify(utilisateurRepository).majIdentifiant("user-1", "jean.dupont-2");
  }

  @Test
  void majIdentifiant_dejaUtilise_retourne400() {
    when(utilisateurRepository.identifiantDejaUtilise("bob", "user-1")).thenReturn(true);

    final ResponseEntity<Map<String, Object>> rep =
        controller.majIdentifiant(
            new RequeteIdentifiant("bob", "mdp", null), authPour("user-1", "user"), httpRequest);

    assertEquals(HttpStatus.BAD_REQUEST, rep.getStatusCode());
    verify(utilisateurRepository, never()).majIdentifiant(anyString(), anyString());
  }

  @Test
  void changerMotDePasse_motDePasseActuelIncorrect_neRevoqueAucuneSession() {
    when(passwordEncoder.matches("faux", "")).thenReturn(false);

    final RequeteMotDePasse requete = new RequeteMotDePasse("faux", "nouveau123456789");
    final ResponseEntity<Map<String, Object>> rep =
        controller.changerMotDePasse(requete, authPour("user-1", "user"));

    assertEquals(HttpStatus.BAD_REQUEST, rep.getStatusCode());
    verify(sessionRepository, never()).findByPrincipalName(anyString());
    verify(utilisateurRepository, never()).changerMotDePasse(anyString(), anyString());
  }

  @Test
  void changerMotDePasse_seuilDeMotsDePasseIncorrects_bloqueEtJournaliseUneFois() {
    when(passwordEncoder.matches("faux", "")).thenReturn(false);
    final RequeteMotDePasse requete = new RequeteMotDePasse("faux", "nouveau123456789");
    final Authentication auth = authPour("user-1", "user");

    for (int i = 0; i < UserController.MAX_ECHECS_MOT_DE_PASSE; i++) {
      assertEquals(
          HttpStatus.BAD_REQUEST, controller.changerMotDePasse(requete, auth).getStatusCode());
    }
    final ResponseEntity<Map<String, Object>> auSeuil = controller.changerMotDePasse(requete, auth);

    assertEquals(HttpStatus.TOO_MANY_REQUESTS, auSeuil.getStatusCode());
    verify(logAdminService, times(1)).logAdmin(eq("warn"), eq("auth"), anyString(), anyMap());
    verify(passwordEncoder, times(UserController.MAX_ECHECS_MOT_DE_PASSE))
        .matches(anyString(), anyString());
  }

  @Test
  void changerMotDePasse_blocage_nAffectePasUnAutreUtilisateur() {
    when(passwordEncoder.matches("faux", "")).thenReturn(false);
    final RequeteMotDePasse requete = new RequeteMotDePasse("faux", "nouveau123456789");
    for (int i = 0; i <= UserController.MAX_ECHECS_MOT_DE_PASSE; i++) {
      controller.changerMotDePasse(requete, authPour("user-1", "user"));
    }

    final ResponseEntity<Map<String, Object>> rep =
        controller.changerMotDePasse(requete, authPour("user-2", "user"));

    assertEquals(HttpStatus.BAD_REQUEST, rep.getStatusCode());
  }

  @Test
  void changerMotDePasse_champsNull_retourne400() {
    final RequeteMotDePasse requete = new RequeteMotDePasse(null, null);

    final ResponseEntity<Map<String, Object>> rep =
        controller.changerMotDePasse(requete, authPour("user-1", "user"));

    assertEquals(HttpStatus.BAD_REQUEST, rep.getStatusCode());
    verify(utilisateurRepository, never()).changerMotDePasse(anyString(), anyString());
  }

  @Test
  void changerMotDePasse_nouveauTropCourt_retourne400() {
    final RequeteMotDePasse requete = new RequeteMotDePasse("actuel12345678", "court");

    final ResponseEntity<Map<String, Object>> rep =
        controller.changerMotDePasse(requete, authPour("user-1", "user"));

    assertEquals(HttpStatus.BAD_REQUEST, rep.getStatusCode());
    verify(utilisateurRepository, never()).changerMotDePasse(anyString(), anyString());
  }

  @Test
  void lireProfil_utilisateurExistant_retourne200AvecProfil() {
    when(utilisateurRepository.lireEmails("user-1"))
        .thenReturn(Optional.of(new UtilisateurRepository.EmailsUtilisateur("test@test.fr", null)));

    final ResponseEntity<ProfilUtilisateur> rep = controller.lireProfil(authPour("user-1", "user"));

    assertEquals(HttpStatus.OK, rep.getStatusCode());
    assertEquals("test@test.fr", rep.getBody().email());
    assertEquals("login", rep.getBody().identifiant());
  }

  @Test
  void lireProfil_totpActifEnBaseMaisPrincipalPerime_rendLaValeurDeLaBase() {
    when(utilisateurRepository.lireEmails("user-1"))
        .thenReturn(Optional.of(new UtilisateurRepository.EmailsUtilisateur("test@test.fr", null)));
    when(utilisateurRepository.deuxFacteursActif("user-1")).thenReturn(true);

    // authPour fabrique un principal dont twoFactorActif est faux, comme une session ouverte
    // avant l'activation du TOTP.
    final ResponseEntity<ProfilUtilisateur> rep = controller.lireProfil(authPour("user-1", "user"));

    assertEquals(HttpStatus.OK, rep.getStatusCode());
    assertTrue(rep.getBody().twoFactorActif());
  }

  @Test
  void lireProfil_utilisateurAbsent_retourne404() {
    when(utilisateurRepository.lireEmails("user-1")).thenReturn(Optional.empty());

    final ResponseEntity<ProfilUtilisateur> rep = controller.lireProfil(authPour("user-1", "user"));

    assertEquals(HttpStatus.NOT_FOUND, rep.getStatusCode());
  }
}
