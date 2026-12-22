/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import fr.strapontin.web.ErreurMetier;
import fr.strapontin.web.config.ConfigService;
import fr.strapontin.web.email.EmailService;
import fr.strapontin.web.securite.UtilisateurDetails;
import fr.strapontin.web.utilisateur.ReauthentificationCompte;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;

/**
 * Actions sur un compte : rien n'est fait sans preuve d'identité de l'administrateur.
 *
 * @since 3.2.7
 * @author Kwaite
 */
class AdminControllerReauthentificationTest {

  private static final RequeteReauthentification FAUSSE =
      new RequeteReauthentification("faux", null);

  private AdminService adminService;
  private AdminController controller;
  private Authentication auth;

  @BeforeEach
  void preparer() {
    adminService = mock(AdminService.class);
    final ReauthentificationCompte reauthentification = mock(ReauthentificationCompte.class);
    doThrow(new ErreurMetier("Mot de passe ou code incorrect.", 422))
        .when(reauthentification)
        .exiger(any(), any(), any());
    controller =
        new AdminController(
            adminService,
            mock(AdminRevocationService.class),
            mock(EmailService.class),
            mock(ConfigService.class),
            reauthentification);
    auth = mock(Authentication.class);
    when(auth.getPrincipal())
        .thenReturn(
            new UtilisateurDetails("a", "admin", "a@test.fr", "", "admin", false, false, false));
  }

  @Test
  void supprimerUtilisateur_sonPropreCompte_estRefuse() {
    assertEquals(400, controller.supprimerUtilisateur("a", FAUSSE, auth).getStatusCode().value());

    verifyNoInteractions(adminService);
  }

  @Test
  void actionsSensibles_preuveRefusee_neFontRien() {
    assertThrows(ErreurMetier.class, () -> controller.supprimerUtilisateur("u", FAUSSE, auth));
    assertThrows(ErreurMetier.class, () -> controller.reinitialiserMdp("u", FAUSSE, auth));
    assertThrows(ErreurMetier.class, () -> controller.reinitialiserTotp("u", FAUSSE, auth));
    assertThrows(
        ErreurMetier.class,
        () ->
            controller.modifierUtilisateur(
                "u", new RequeteModifierUtilisateur(null, null, "admin", "faux", null), auth));
    assertThrows(
        ErreurMetier.class,
        () ->
            controller.modifierUtilisateur(
                "u", new RequeteModifierUtilisateur(null, "x@test.fr", null, null, null), auth));

    verifyNoInteractions(adminService);
  }
}
