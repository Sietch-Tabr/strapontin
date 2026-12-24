/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.utilisateur;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fr.strapontin.web.config.ConfigService;
import fr.strapontin.web.securite.UtilisateurDetails;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.session.FindByIndexNameSessionRepository;

/**
 * Tests unitaires de {@link ParametresRestController}.
 *
 * @since 2.7.11
 * @author Kwaite
 */
class ParametresRestControllerTest {

  private ParametresService parametresService;
  private ConfigService configService;
  private ParametresRestController controller;
  private Authentication auth;

  @BeforeEach
  void setUp() {
    parametresService = mock(ParametresService.class);
    configService = mock(ConfigService.class);
    controller =
        new ParametresRestController(
            parametresService,
            configService,
            mock(ReauthentificationCompte.class),
            mock(FindByIndexNameSessionRepository.class));

    final UtilisateurDetails details =
        new UtilisateurDetails("u1", "alice", "alice@test.fr", "hash", "user", false, false, false);
    auth = mock(Authentication.class);
    when(auth.getPrincipal()).thenReturn(details);
  }

  @Test
  void emailChange_adresseIdentiqueALActuelle_retourne400() {
    final var reponse =
        controller.emailChange(new RequeteEmailChange("alice@test.fr", "mdp", null), auth);

    assertEquals(400, reponse.getStatusCode().value());
    verify(parametresService, never()).demanderChangementEmail(any(), anyString(), anyString());
  }

  @Test
  void emailChange_adresseDejaUtilisee_repondCommePourUneAdresseLibre() {
    preparerEnvoiPossible();
    when(parametresService.emailDejaUtilise("bob@test.fr", "u1")).thenReturn(true);

    final var reponse =
        controller.emailChange(new RequeteEmailChange("bob@test.fr", "mdp", null), auth);

    assertEquals(200, reponse.getStatusCode().value());
    verify(parametresService, never()).demanderChangementEmail(any(), anyString(), anyString());
    verify(parametresService).noterDemandeSansSuite("u1", "bob@test.fr");
  }

  @Test
  void emailChange_envoiEmailIndisponible_retourne503() {
    when(parametresService.emailDejaUtilise("bob@test.fr", "u1")).thenReturn(false);
    when(parametresService.emailDisponible()).thenReturn(false);

    final var reponse =
        controller.emailChange(new RequeteEmailChange("bob@test.fr", "mdp", null), auth);

    assertEquals(503, reponse.getStatusCode().value());
  }

  @Test
  void emailChange_publicBaseUrlNonConfiguree_retourne503() {
    when(parametresService.emailDejaUtilise("bob@test.fr", "u1")).thenReturn(false);
    when(parametresService.emailDisponible()).thenReturn(true);
    when(configService.lireConfig("PUBLIC_BASE_URL")).thenReturn(Optional.empty());

    final var reponse =
        controller.emailChange(new RequeteEmailChange("bob@test.fr", "mdp", null), auth);

    assertEquals(503, reponse.getStatusCode().value());
    verify(parametresService, never()).demanderChangementEmail(any(), anyString(), anyString());
  }

  @Test
  void emailChange_toutValide_declencheLeChangementEtRetourne200() {
    when(parametresService.emailDejaUtilise("bob@test.fr", "u1")).thenReturn(false);
    when(parametresService.emailDisponible()).thenReturn(true);
    when(configService.lireConfig("PUBLIC_BASE_URL"))
        .thenReturn(Optional.of("https://strapontin.kwaite.fr"));

    final var reponse =
        controller.emailChange(new RequeteEmailChange(" Bob@Test.fr ", "mdp", null), auth);

    assertEquals(200, reponse.getStatusCode().value());
    assertEquals(Boolean.TRUE, reponse.getBody().get("succes"));
    verify(parametresService)
        .demanderChangementEmail(
            any(UtilisateurDetails.class), eq("bob@test.fr"), eq("https://strapontin.kwaite.fr"));
  }

  private void preparerEnvoiPossible() {
    when(parametresService.emailDejaUtilise(anyString(), anyString())).thenReturn(false);
    when(parametresService.emailDisponible()).thenReturn(true);
    when(configService.lireConfig("PUBLIC_BASE_URL"))
        .thenReturn(Optional.of("https://strapontin.kwaite.fr"));
  }

  @Test
  void emailChange_quatriemeDemandeDuMemeCompteDansLHeure_retourne429() {
    preparerEnvoiPossible();
    for (int i = 0; i < 3; i++) {
      assertEquals(
          200,
          controller
              .emailChange(new RequeteEmailChange("dest" + i + "@test.fr", "mdp", null), auth)
              .getStatusCode()
              .value());
    }

    final var reponse =
        controller.emailChange(new RequeteEmailChange("dest9@test.fr", "mdp", null), auth);

    assertEquals(429, reponse.getStatusCode().value());
    verify(parametresService, times(3)).demanderChangementEmail(any(), anyString(), anyString());
  }

  @Test
  void emailChange_troisiemeConfirmationVersLaMemeAdresse_retourne429MemeDepuisUnAutreCompte() {
    preparerEnvoiPossible();
    final UtilisateurDetails autre =
        new UtilisateurDetails("u2", "bob", "bob@test.fr", "hash", "user", false, false, false);
    final Authentication authAutre = mock(Authentication.class);
    when(authAutre.getPrincipal()).thenReturn(autre);
    controller.emailChange(new RequeteEmailChange("tiers@test.fr", "mdp", null), auth);
    controller.emailChange(new RequeteEmailChange("tiers@test.fr", "mdp", null), authAutre);

    final var reponse =
        controller.emailChange(new RequeteEmailChange("Tiers@Test.fr", "mdp", null), auth);

    assertEquals(429, reponse.getStatusCode().value());
    verify(parametresService, times(2)).demanderChangementEmail(any(), anyString(), anyString());
  }

  @Test
  void emailChange_demandeInvalide_neConsommePasLeQuota() {
    preparerEnvoiPossible();
    for (int i = 0; i < 5; i++) {
      controller.emailChange(new RequeteEmailChange("alice@test.fr", "mdp", null), auth);
    }

    final var reponse =
        controller.emailChange(new RequeteEmailChange("bob@test.fr", "mdp", null), auth);

    assertEquals(200, reponse.getStatusCode().value());
  }

  @Test
  void stats_idUtilisateurFourni_delegueAuService() {
    when(parametresService.stats("u1")).thenReturn(Map.of("nbArtistes", 3, "nbSalles", 1));

    final var reponse = controller.stats(auth);

    assertEquals(200, reponse.getStatusCode().value());
    assertEquals(3, reponse.getBody().get("nbArtistes"));
  }

  @Test
  void confirmerEmail_succes_redirige302VersCompteAvecSucces() {
    when(parametresService.confirmerEmail("token-abc", "u1"))
        .thenReturn(
            new ParametresService.ResultatConfirmation(
                ParametresService.ResultatConfirmation.Statut.OK, "u1"));

    final var reponse =
        controller.confirmerEmail("token-abc", auth, mock(HttpServletRequest.class));

    assertEquals(302, reponse.getStatusCode().value());
    assertEquals(
        "/parametres?succes=email-confirme#compte", reponse.getHeaders().getLocation().toString());
  }

  @Test
  void confirmerEmail_lienExpire_redirige302VersErreurLienExpire() {
    when(parametresService.confirmerEmail("token-abc", "u1"))
        .thenReturn(
            new ParametresService.ResultatConfirmation(
                ParametresService.ResultatConfirmation.Statut.LIEN_EXPIRE, "u1"));

    final var reponse =
        controller.confirmerEmail("token-abc", auth, mock(HttpServletRequest.class));

    assertEquals(302, reponse.getStatusCode().value());
    assertEquals(
        "/parametres?erreur=lien-expire#compte", reponse.getHeaders().getLocation().toString());
  }
}
