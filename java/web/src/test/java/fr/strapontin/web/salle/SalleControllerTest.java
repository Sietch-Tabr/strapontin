/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.salle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fr.strapontin.web.BudgetRecherchesExternes;
import fr.strapontin.web.ErreurMetier;
import fr.strapontin.web.admin.LogAdminService;
import fr.strapontin.web.email.EmailService;
import fr.strapontin.web.securite.UtilisateurDetails;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;

/**
 * Tests unitaires de {@link SalleController}.
 *
 * <p>Vérifie la délégation à {@link SalleService} et la validation manuelle du contrôleur
 * (nom vide/trop long, conversions blank→null des identifiants externes). Les tests de
 * {@code signalerManquante} vivent dans {@link SalleSignalementControllerTest}.
 *
 * @since 2.6.6
 * @author Kwaite
 */
@ExtendWith(MockitoExtension.class)
class SalleControllerTest {

  @Mock private SalleService salleService;
  @Mock private ConfirmationLieu confirmationLieu;
  @Mock private EmailService emailService;

  private SalleController controller;
  private Authentication auth;

  @BeforeEach
  void setUp() {
    controller =
        new SalleController(
            salleService,
            emailService,
            new BudgetRecherchesExternes(mock(LogAdminService.class)),
            confirmationLieu);
    final UtilisateurDetails ud =
        new UtilisateurDetails("user-1", "kwaite", "k@test.fr", "", "user", false, false, false);
    auth = mock(Authentication.class);
    when(auth.getPrincipal()).thenReturn(ud);
  }

  @Test
  void listerSalles_userIdEtRecherche_delegueAuService() {
    final ReponseSalles attendu = new ReponseSalles(List.of(), List.of(), false);
    when(salleService.lister("user-1", "zenith")).thenReturn(attendu);

    final ResponseEntity<ReponseSalles> rep = controller.listerSalles("zenith", auth);

    assertEquals(HttpStatus.OK, rep.getStatusCode());
    assertEquals(attendu, rep.getBody());
  }

  @Test
  void ajouterSalle_nomValide_retourne201EtDelegueAuService() {
    when(confirmationLieu.lieuTicketmaster("tm-123")).thenReturn("tm-123");
    final ResponseEntity<Map<String, Object>> rep =
        controller.ajouterSalle(new RequeteAjouter("Olympia", "tm-123"), auth);

    assertEquals(HttpStatus.CREATED, rep.getStatusCode());
    assertEquals(true, rep.getBody().get("succes"));
    verify(salleService)
        .ajouter(
            new SalleService.DonneesAjoutSalle("user-1", "Olympia", "tm-123", null, null, null));
  }

  @Test
  void ajouterSalle_nomVide_retourne400SansDelegation() {
    final ResponseEntity<Map<String, Object>> rep =
        controller.ajouterSalle(new RequeteAjouter("   ", null), auth);

    assertEquals(HttpStatus.BAD_REQUEST, rep.getStatusCode());
    verify(salleService, never()).ajouter(any());
  }

  @Test
  void ajouterSalle_nomTropLong_retourne400() {
    final ResponseEntity<Map<String, Object>> rep =
        controller.ajouterSalle(new RequeteAjouter("a".repeat(201), null), auth);

    assertEquals(HttpStatus.BAD_REQUEST, rep.getStatusCode());
  }

  @Test
  void ajouterSalle_identifiantsExternesBlancs_convertisEnNull() {
    controller.ajouterSalle(new RequeteAjouter("Olympia", "  ", "", "  ", null), auth);

    verify(salleService)
        .ajouter(new SalleService.DonneesAjoutSalle("user-1", "Olympia", null, null, null, null));
  }

  @Test
  void ajouterSalle_identifiantsExternesPresents_sontStrippes() {
    when(confirmationLieu.lieuTicketmaster("tm-123")).thenReturn("tm-123");
    when(confirmationLieu.lieuOsm("osm-1")).thenReturn("osm-1");
    when(confirmationLieu.lieuWikidata("Q42")).thenReturn("Q42");
    controller.ajouterSalle(
        new RequeteAjouter("Olympia", " tm-123 ", " osm-1 ", "Q42", null), auth);

    verify(salleService)
        .ajouter(
            new SalleService.DonneesAjoutSalle(
                "user-1", "Olympia", "tm-123", "osm-1", "Q42", null));
  }

  @Test
  void supprimerSalle_salleExistante_delegueAuServiceEtRetourne204() {
    final UUID salleId = UUID.fromString("00000000-0000-0000-0000-000000000001");

    final ResponseEntity<Void> rep = controller.supprimerSalle(salleId, auth);

    assertEquals(HttpStatus.NO_CONTENT, rep.getStatusCode());
    verify(salleService).supprimer("user-1", salleId);
  }

  @Test
  void listerSalles_rechercheTropFrequente_leveErreur429() {
    when(salleService.lister("user-1", "zenith"))
        .thenReturn(new ReponseSalles(List.of(), List.of(), false));
    for (int i = 0; i < 15; i++) {
      controller.listerSalles("zenith", auth);
    }

    final ErreurMetier erreur =
        assertThrows(ErreurMetier.class, () -> controller.listerSalles("zenith", auth));

    assertEquals(429, erreur.getStatus());
  }
}
