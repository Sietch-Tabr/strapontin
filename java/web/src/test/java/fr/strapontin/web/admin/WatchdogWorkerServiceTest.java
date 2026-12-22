/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fr.strapontin.web.email.EmailAlerteService;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Tests unitaires pour {@link WatchdogWorkerService}.
 *
 * <p>Couvre la résolution du destinataire via {@link
 * EmailAlerteService#obtenirDestinataireAlerte()} (plus de lecture directe de CONTACT_EMAIL).
 *
 * @since 2.7.0
 * @author Kwaite
 */
class WatchdogWorkerServiceTest {

  private NamedParameterJdbcTemplate jdbc;
  private EmailAlerteService emailAlerteService;
  private WatchdogWorkerService service;

  @BeforeEach
  void setUp() {
    jdbc = mock(NamedParameterJdbcTemplate.class);
    emailAlerteService = mock(EmailAlerteService.class);
    service = new WatchdogWorkerService(jdbc, emailAlerteService);
  }

  @Test
  void verifier_workerInactifEtDestinataireDisponible_envoieAlerte() {
    when(jdbc.queryForObject(anyString(), anyMap(), eq(Instant.class))).thenReturn(null);
    when(emailAlerteService.obtenirDestinataireAlerte())
        .thenReturn(Optional.of("alerte@exemple.fr"));

    service.verifier();

    verify(emailAlerteService).envoyerAlerteWorkerInactif(eq("alerte@exemple.fr"), any(), eq(3));
  }

  @Test
  void verifier_aucunDestinataireDisponible_neFaitRien() {
    when(jdbc.queryForObject(anyString(), anyMap(), eq(Instant.class))).thenReturn(null);
    when(emailAlerteService.obtenirDestinataireAlerte()).thenReturn(Optional.empty());

    service.verifier();

    verify(emailAlerteService, never()).envoyerAlerteWorkerInactif(anyString(), any(), anyInt());
  }

  @Test
  void verifier_workerActifRecemment_neConsultePasLeDestinataire() {
    final Instant recent = Instant.now().minus(1, ChronoUnit.HOURS);
    when(jdbc.queryForObject(anyString(), anyMap(), eq(Instant.class))).thenReturn(recent);

    service.verifier();

    verify(emailAlerteService, never()).obtenirDestinataireAlerte();
  }

  @Test
  void verifier_workerInactifDepuisPlusDeTroisHeures_envoieAlerteAvecLaDateDeLaDerniereExecution() {
    final Instant ancien = Instant.now().minus(4, ChronoUnit.HOURS);
    when(jdbc.queryForObject(anyString(), anyMap(), eq(Instant.class))).thenReturn(ancien);
    when(emailAlerteService.obtenirDestinataireAlerte())
        .thenReturn(Optional.of("alerte@exemple.fr"));

    service.verifier();

    verify(emailAlerteService)
        .envoyerAlerteWorkerInactif(eq("alerte@exemple.fr"), eq(ancien.toString()), eq(3));
  }

  @Test
  void verifier_deuxControlesRapprochesSurWorkerInactif_neEnvoieQuUneAlerte() {
    when(jdbc.queryForObject(anyString(), anyMap(), eq(Instant.class))).thenReturn(null);
    when(emailAlerteService.obtenirDestinataireAlerte())
        .thenReturn(Optional.of("alerte@exemple.fr"));
    when(emailAlerteService.envoyerAlerteWorkerInactif(anyString(), any(), anyInt()))
        .thenReturn(true);

    service.verifier();
    service.verifier();

    verify(emailAlerteService, times(1)).envoyerAlerteWorkerInactif(anyString(), any(), anyInt());
  }

  @Test
  void verifier_alerteNonPartie_estRetenteeAuControleSuivant() {
    when(jdbc.queryForObject(anyString(), anyMap(), eq(Instant.class))).thenReturn(null);
    when(emailAlerteService.obtenirDestinataireAlerte())
        .thenReturn(Optional.of("alerte@exemple.fr"));

    service.verifier();
    service.verifier();

    verify(emailAlerteService, times(2)).envoyerAlerteWorkerInactif(anyString(), any(), anyInt());
  }
}
