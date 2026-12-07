/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.notification;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.resend.Resend;
import com.resend.services.emails.Emails;
import com.resend.services.emails.model.CreateEmailOptions;
import fr.strapontin.worker.ConfigServiceWorker;
import fr.strapontin.worker.quota.GestionQuotaResendWorker;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * Tests unitaires pour {@link EmailCompteService}.
 *
 * @since 3.0.0
 * @author Kwaite
 */
class EmailCompteServiceTest {

  private static final java.time.Clock HORLOGE_PARIS =
      java.time.Clock.system(java.time.ZoneId.of("Europe/Paris"));

  private ConfigServiceWorker configService;
  private GestionQuotaResendWorker gestionQuotaResendWorker;

  @BeforeEach
  void setUp() {
    configService = mock(ConfigServiceWorker.class);
    gestionQuotaResendWorker = mock(GestionQuotaResendWorker.class);
  }

  @Test
  void envoyerRelanceInactivite_cleAbsente_neTenteAucunEnvoi() {
    when(configService.lireConfig("RESEND_API_KEY")).thenReturn(Optional.empty());
    final EmailCompteService service =
        new EmailCompteService(
            configService, gestionQuotaResendWorker, cle -> mock(Resend.class), HORLOGE_PARIS);

    assertFalse(service.envoyerRelanceInactivite("a@test.fr", 15));

    verify(gestionQuotaResendWorker, never()).reserverEnvoi();
  }

  @Test
  void envoyerRelanceInactivite_quotaAtteint_neContactePasResend() {
    when(configService.lireConfig("RESEND_API_KEY")).thenReturn(Optional.of("re_test"));
    when(gestionQuotaResendWorker.reserverEnvoi()).thenReturn(false);
    final EmailCompteService service =
        new EmailCompteService(
            configService, gestionQuotaResendWorker, cle -> mock(Resend.class), HORLOGE_PARIS);

    assertFalse(service.envoyerRelanceInactivite("a@test.fr", 15));
  }

  @Test
  void envoyerRelanceInactivite_succes_envoieViaResend() throws Exception {
    when(configService.lireConfig("RESEND_API_KEY")).thenReturn(Optional.of("re_test"));
    when(configService.lireConfig("CONTACT_EMAIL")).thenReturn(Optional.of("contact@test.fr"));
    when(configService.lireConfig("PUBLIC_BASE_URL"))
        .thenReturn(Optional.of("https://strapontin.fr"));
    when(gestionQuotaResendWorker.reserverEnvoi()).thenReturn(true);
    final Resend resendMock = mock(Resend.class);
    final Emails emailsMock = mock(Emails.class);
    when(resendMock.emails()).thenReturn(emailsMock);
    final ZoneId paris = ZoneId.of("Europe/Paris");
    final Clock horloge = Clock.fixed(Instant.parse("2026-12-07T23:30:00Z"), paris);
    final EmailCompteService service =
        new EmailCompteService(configService, gestionQuotaResendWorker, cle -> resendMock, horloge);

    assertTrue(service.envoyerRelanceInactivite("a@test.fr", 15));

    final ArgumentCaptor<CreateEmailOptions> options =
        ArgumentCaptor.forClass(CreateEmailOptions.class);
    verify(emailsMock).send(options.capture());
    // 23 h 30 UTC est déjà le 8 décembre à Paris : 8 + 15 jours.
    final String dateLimite = "23 décembre 2026";
    assertTrue(options.getValue().getHtml().contains("avant le " + dateLimite + " inclus"));
    assertTrue(options.getValue().getText().contains("avant le " + dateLimite + " inclus"));
    assertTrue(options.getValue().getText().contains("Me reconnecter : https://strapontin.fr"));
    assertFalse(options.getValue().getHtml().contains("%d"));
  }

  @Test
  void envoyerNouvelleVersion_compositionEnEchec_neConsommeAucunEnvoiDuQuota() {
    when(configService.lireConfig("RESEND_API_KEY")).thenReturn(Optional.of("re_test"));
    when(configService.lireConfig("CONTACT_EMAIL")).thenReturn(Optional.of("contact@test.fr"));
    when(configService.lireConfig("PUBLIC_BASE_URL"))
        .thenReturn(Optional.of("https://strapontin.fr"));
    final EmailCompteService service =
        new EmailCompteService(
            configService, gestionQuotaResendWorker, cle -> mock(Resend.class), HORLOGE_PARIS);

    assertFalse(service.envoyerNouvelleVersion(null, "3.2.4"));

    verify(gestionQuotaResendWorker, never()).reserverEnvoi();
  }

  @Test
  void envoyerRelanceInvitation_succes_envoieViaResend() throws Exception {
    when(configService.lireConfig("RESEND_API_KEY")).thenReturn(Optional.of("re_test"));
    when(configService.lireConfig("CONTACT_EMAIL")).thenReturn(Optional.of("contact@test.fr"));
    when(configService.lireConfig("PUBLIC_BASE_URL"))
        .thenReturn(Optional.of("https://strapontin.fr"));
    when(gestionQuotaResendWorker.reserverEnvoi()).thenReturn(true);
    final Resend resendMock = mock(Resend.class);
    final Emails emailsMock = mock(Emails.class);
    when(resendMock.emails()).thenReturn(emailsMock);
    final EmailCompteService service =
        new EmailCompteService(
            configService, gestionQuotaResendWorker, cle -> resendMock, HORLOGE_PARIS);

    assertTrue(
        service.envoyerRelanceInvitation(
            "b@test.fr",
            "https://strapontin.fr/reset-password?token=abc",
            LocalDate.of(2026, 10, 10)));

    verify(emailsMock).send(any(CreateEmailOptions.class));
  }

  @Test
  void envoyerRelanceInvitation_echecResend_retourneFalseSansException() throws Exception {
    when(configService.lireConfig("RESEND_API_KEY")).thenReturn(Optional.of("re_test"));
    when(configService.lireConfig("CONTACT_EMAIL")).thenReturn(Optional.of("contact@test.fr"));
    when(configService.lireConfig("PUBLIC_BASE_URL"))
        .thenReturn(Optional.of("https://strapontin.fr"));
    when(gestionQuotaResendWorker.reserverEnvoi()).thenReturn(true);
    final Resend resendMock = mock(Resend.class);
    final Emails emailsMock = mock(Emails.class);
    when(resendMock.emails()).thenReturn(emailsMock);
    when(emailsMock.send(any(CreateEmailOptions.class))).thenThrow(new RuntimeException("panne"));
    final EmailCompteService service =
        new EmailCompteService(
            configService, gestionQuotaResendWorker, cle -> resendMock, HORLOGE_PARIS);

    assertFalse(
        service.envoyerRelanceInvitation(
            "b@test.fr", "https://strapontin.fr/x", LocalDate.of(2026, 10, 10)));
  }
}
