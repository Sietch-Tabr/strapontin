/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fr.strapontin.web.ErreurMetier;
import fr.strapontin.web.admin.LogAdminService;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Tests unitaires pour {@link IdentifiantOublieController} : réponse identique quel que soit le
 * compte, envoi hors requête, cadence par adresse et plafond horaire commun.
 *
 * @since 3.2.5
 * @author Kwaite
 */
class IdentifiantOublieControllerTest {

  private IdentifiantOublieService service;
  private LogAdminService logAdminService;
  private IdentifiantOublieController controller;

  @BeforeEach
  void setUp() {
    service = mock(IdentifiantOublieService.class);
    logAdminService = mock(LogAdminService.class);
    controller = new IdentifiantOublieController(service, logAdminService, Runnable::run);
  }

  @Test
  void identifiantOublie_quotaEpuise_leDitSansRienDeleguer() {
    when(service.envoiImpossible()).thenReturn(true);
    final var demande = new IdentifiantOublieRequest("a@test.fr");

    assertThrows(ErreurMetier.class, () -> controller.identifiantOublie(demande));

    verify(service, never()).envoyer(anyString());
  }

  @Test
  void identifiantOublie_emailBlanc_neDelegueRienEtRetourne200() {
    final var reponse = controller.identifiantOublie(new IdentifiantOublieRequest("  "));

    assertEquals(200, reponse.getStatusCode().value());
    verify(service, never()).envoyer(anyString());
  }

  @Test
  void identifiantOublie_emailPresent_normaliseEtDelegueAuService() {
    final var reponse =
        controller.identifiantOublie(new IdentifiantOublieRequest(" Alice@Test.FR "));

    assertEquals(200, reponse.getStatusCode().value());
    assertEquals(Boolean.TRUE, reponse.getBody().get("succes"));
    verify(service).envoyer("alice@test.fr");
  }

  @Test
  void identifiantOublie_envoiHorsRequete_reponseAvantLEnvoi() {
    final List<Runnable> enAttente = new ArrayList<>();
    final var controleur =
        new IdentifiantOublieController(service, logAdminService, enAttente::add);

    final var reponse = controleur.identifiantOublie(new IdentifiantOublieRequest("alice@test.fr"));

    assertEquals(200, reponse.getStatusCode().value());
    verify(service, never()).envoyer(anyString());
    assertEquals(1, enAttente.size());
    enAttente.get(0).run();
    verify(service).envoyer("alice@test.fr");
  }

  @Test
  void identifiantOublie_envoiEnEchec_neChangeNiLaReponseNiLExecuteur() {
    doThrow(new IllegalStateException("panne alice@test.fr")).when(service).envoyer(anyString());

    final var reponse = controller.identifiantOublie(new IdentifiantOublieRequest("alice@test.fr"));

    assertEquals(200, reponse.getStatusCode().value());
    verify(service).envoyer("alice@test.fr");
  }

  @Test
  void identifiantOublie_auDelaDuQuotaParAdresse_estIgnoreEtConsigneSansCiterLAdresse() {
    for (int i = 0; i <= IdentifiantOublieController.MAX_DEMANDES_PAR_ADRESSE + 2; i++) {
      final var reponse =
          controller.identifiantOublie(new IdentifiantOublieRequest("Alice@Test.fr"));
      assertEquals(200, reponse.getStatusCode().value());
      assertEquals(Boolean.TRUE, reponse.getBody().get("succes"));
    }

    verify(service, times(IdentifiantOublieController.MAX_DEMANDES_PAR_ADRESSE))
        .envoyer("alice@test.fr");
    // Consigné une seule fois pour la fenêtre, et sans l'adresse.
    verify(logAdminService, times(1))
        .logAdmin(
            eq("warn"),
            eq("auth"),
            argThat(message -> message.contains("adresse") && !message.contains("alice")));
  }

  @Test
  void identifiantOublie_auDelaDuPlafondHoraireCommun_estIgnoreEtConsigne() {
    for (int i = 0; i < IdentifiantOublieController.MAX_DEMANDES_PAR_HEURE + 3; i++) {
      final var reponse =
          controller.identifiantOublie(new IdentifiantOublieRequest("compte" + i + "@test.fr"));
      assertEquals(200, reponse.getStatusCode().value());
    }

    verify(service, times(IdentifiantOublieController.MAX_DEMANDES_PAR_HEURE))
        .envoyer(argThat(adresse -> adresse.startsWith("compte")));
    verify(logAdminService, times(1))
        .logAdmin(eq("warn"), eq("auth"), argThat(message -> message.contains("plafond horaire")));
  }

  @Test
  void identifiantOublie_adresseSansDemandeAbusive_neConsigneRien() {
    controller.identifiantOublie(new IdentifiantOublieRequest("alice@test.fr"));

    verify(logAdminService, never()).logAdmin(anyString(), anyString(), anyString());
    verify(logAdminService, never()).logAdmin(anyString(), anyString(), anyString(), anyMap());
  }

  @Test
  void arreterEnvoi_executeurDuControleur_estArrete() {
    final ExecutorService executeur = Executors.newSingleThreadExecutor();
    final var controleur = new IdentifiantOublieController(service, logAdminService, executeur);

    controleur.arreterEnvoi();

    assertTrue(executeur.isShutdown());
  }
}
