/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.notification;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.resend.Resend;
import com.resend.services.emails.Emails;
import com.resend.services.emails.model.CreateEmailOptions;
import fr.strapontin.worker.ConfigServiceWorker;
import fr.strapontin.worker.quota.GestionQuotaResendWorker;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

/**
 * Envoi du digest e-mail : l'échec de l'écriture du signalement du canal perdu,
 * après l'envoi, ne doit pas faire renvoyer le message.
 * @since 3.2.4
 * @author Kwaite
 */
class NotificationEmailDigestServiceTest {

  private final ConfigServiceWorker configService = mock(ConfigServiceWorker.class);
  private final GestionQuotaResendWorker quota = mock(GestionQuotaResendWorker.class);
  private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
  private final Resend resend = mock(Resend.class);
  private final Emails emails = mock(Emails.class);
  private NotificationEmailDigestService service;

  @BeforeEach
  void preparer() {
    when(configService.lireConfig("RESEND_API_KEY")).thenReturn(Optional.of("re_test"));
    when(configService.lireConfig("CONTACT_EMAIL")).thenReturn(Optional.of("contact@test.fr"));
    when(configService.lireConfig("PUBLIC_BASE_URL"))
        .thenReturn(Optional.of("https://strapontin.fr"));
    when(quota.reserverEnvoi()).thenReturn(true);
    when(resend.emails()).thenReturn(emails);
    service = new NotificationEmailDigestService(configService, quota, cle -> resend, jdbc);
  }

  private static List<NotificationDigestService.ConcertNotif> concerts() {
    return List.of(
        new NotificationDigestService.ConcertNotif(
            "Artiste",
            "2027-05-05",
            "Salle",
            "Paris",
            "https://t.test/1",
            "c1",
            "artiste",
            "ticketmaster",
            "onsale",
            false));
  }

  private static NotificationDigestService.ConfigNotifUser config(final boolean canalPerdu) {
    return new NotificationDigestService.ConfigNotifUser(
        true, true, false, false, "quotidien", canalPerdu, canalPerdu ? "appareil_retire" : null);
  }

  @Test
  void envoyerEmail_ecritureDuSignalementEnEchecApresEnvoi_retourneVraiSansRenvoi()
      throws Exception {
    when(jdbc.update(anyString(), any(SqlParameterSource.class)))
        .thenThrow(new DataAccessResourceFailureException("base indisponible"));

    final boolean envoye = service.envoyerEmail("u1", "a@test.fr", concerts(), config(true));

    assertTrue(envoye);
    verify(emails).send(any(CreateEmailOptions.class));
    verify(jdbc).update(anyString(), any(SqlParameterSource.class));
  }

  @Test
  void envoyerEmail_sansCanalPerdu_neMarqueAucunSignalement() throws Exception {
    final boolean envoye = service.envoyerEmail("u1", "a@test.fr", concerts(), config(false));

    assertTrue(envoye);
    verify(emails).send(any(CreateEmailOptions.class));
    verifyNoInteractions(jdbc);
  }

  @Test
  void envoyerEmail_echecDEnvoi_retourneFauxEtNeMarquePasLeSignalement() throws Exception {
    when(emails.send(any(CreateEmailOptions.class))).thenThrow(new IllegalStateException("panne"));

    final boolean envoye = service.envoyerEmail("u1", "a@test.fr", concerts(), config(true));

    assertFalse(envoye);
    verifyNoInteractions(jdbc);
  }

  @Test
  void envoyerEmail_compositionEnEchec_neConsommeAucunEnvoiDuQuota() {
    final boolean envoye = service.envoyerEmail("u1", null, concerts(), config(false));

    assertFalse(envoye);
    verify(quota, never()).reserverEnvoi();
    verifyNoInteractions(resend);
  }
}
