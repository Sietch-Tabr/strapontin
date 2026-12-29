/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.email;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.resend.Resend;
import com.resend.core.exception.ResendException;
import com.resend.services.securitychecks.SecurityChecks;
import com.resend.services.securitychecks.model.ListSecurityCheckFindingsResponseSuccess;
import com.resend.services.securitychecks.model.ListSecurityChecksResponseSuccess;
import com.resend.services.securitychecks.model.RecheckSecurityChecksResponseSuccess;
import fr.strapontin.web.ErreurMetier;
import fr.strapontin.web.config.ConfigService;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

/**
 * Tests unitaires de {@link ControlesSecuriteResendService}.
 *
 * @since 3.2.9
 * @author Kwaite
 */
class ControlesSecuriteResendServiceTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private ConfigService config;
  private SecurityChecks controles;
  private ControlesSecuriteResendService service;

  @BeforeEach
  void setUp() {
    config = mock(ConfigService.class);
    controles = mock(SecurityChecks.class);
    final Resend client = mock(Resend.class);
    when(client.securityChecks()).thenReturn(controles);
    when(config.lireConfig("RESEND_API_KEY")).thenReturn(Optional.of("re_test"));
    service = new ControlesSecuriteResendService(config, _ -> client);
  }

  @Test
  void lister_controleEnEchec_rendSonStatutEtSesConstats() throws Exception {
    when(controles.list())
        .thenReturn(
            MAPPER.readValue(
                """
                {"object":"list","has_more":false,"data":[
                  {"id":"api_keys.recently_used","status":"failed","finding_count":2,
                   "updated_at":"2026-12-28T10:00:00Z","dashboard_url":"https://resend.com/x"},
                  {"id":"team.owner_ratio","status":"passed"}]}
                """,
                ListSecurityChecksResponseSuccess.class));

    final List<ControlesSecuriteResendService.ControleSecurite> lus = service.lister();

    assertEquals("failed", lus.getFirst().statut());
    assertEquals(2, lus.getFirst().constats());
    assertEquals(0, lus.getLast().constats());
  }

  @Test
  void listerConstats_bibliothequeEnRetard_donneLaDerniereVersion() throws Exception {
    when(controles.listFindings("sdks.up_to_date"))
        .thenReturn(
            MAPPER.readValue(
                """
                {"object":"list","has_more":false,"data":[
                  {"object":"sdk_version","id":"a","name":"resend-java 4.1.0",
                   "latest_version":"4.36.0"}]}
                """,
                ListSecurityCheckFindingsResponseSuccess.class));

    assertEquals(
        List.of("resend-java 4.1.0 (dernière version : 4.36.0)"),
        service.listerConstats("sdks.up_to_date"));
  }

  @Test
  void relancer_nominal_demandeUneExecution() throws Exception {
    when(controles.recheck()).thenReturn(new RecheckSecurityChecksResponseSuccess());

    service.relancer();

    verify(controles).recheck();
  }

  // Une liste vide se lirait « aucun problème » : l'échec doit se voir.
  @Test
  void lister_cleSansAccesComplet_leveUneErreur() throws Exception {
    when(controles.list()).thenThrow(new ResendException("restricted_api_key"));

    assertEquals(502, assertThrows(ErreurMetier.class, service::lister).getStatus());
  }

  @Test
  void lister_sansCle_leveUneErreur() {
    when(config.lireConfig("RESEND_API_KEY")).thenReturn(Optional.empty());

    assertEquals(400, assertThrows(ErreurMetier.class, service::lister).getStatus());
  }
}
