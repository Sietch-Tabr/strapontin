/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import fr.strapontin.web.ErreurMetier;
import fr.strapontin.web.email.EmailServiceAdmin;
import fr.strapontin.web.securite.UtilisateurDetails;
import fr.strapontin.web.utilisateur.ReauthentificationCompte;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.info.BuildProperties;
import org.springframework.security.core.Authentication;

/**
 * Ré-authentification à la modification de la configuration.
 *
 * @since 3.2.7
 * @author Kwaite
 */
class AdminControllerConfigTest {

  private ConfigAdminService config;
  private ReauthentificationCompte reauthentification;
  private Authentication auth;
  private SystemeAdminController controller;

  @BeforeEach
  void setUp() {
    config = mock(ConfigAdminService.class);
    reauthentification = mock(ReauthentificationCompte.class);
    auth = mock(Authentication.class);
    when(auth.getPrincipal()).thenReturn(mock(UtilisateurDetails.class));
    controller =
        new SystemeAdminController(
            mock(AdminService.class),
            config,
            mock(JobsAdminService.class),
            mock(BanniereService.class),
            mock(WorkerProxyService.class),
            mock(EmailServiceAdmin.class),
            mock(VapidService.class),
            mock(BuildProperties.class),
            reauthentification);
  }

  @ParameterizedTest
  @ValueSource(strings = {"PUBLIC_BASE_URL", "RESEND_API_KEY", "RESEND_WEBHOOK_SECRET"})
  void sauvegarderConfig_cleSensibleSansPreuve_neModifieRien(final String cle) {
    doThrow(new ErreurMetier("Mot de passe incorrect.", 422))
        .when(reauthentification)
        .exiger(any(), any(), any());

    final RequeteConfig requete = new RequeteConfig(cle, "valeur", null, null);

    assertThrows(ErreurMetier.class, () -> controller.sauvegarderConfig(requete, auth));
    verify(config, never()).sauvegarderConfig(any(), any(), any());
  }

  @ParameterizedTest
  @ValueSource(strings = {"CONTACT_EMAIL", "SIGNAL_LIEN"})
  void sauvegarderConfig_autreCle_neDemandePasDePreuve(final String cle) {
    controller.sauvegarderConfig(new RequeteConfig(cle, "valeur", null, null), auth);

    verifyNoInteractions(reauthentification);
  }
}
