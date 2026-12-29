/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

/**
 * Tests unitaires pour {@link SignalementsAdminController}.
 *
 * @since 2.9.0
 * @author Kwaite
 */
class SignalementsAdminControllerTest {

  private SignalementsAdminService service;
  private SignalementsEtablisService etablis;
  private SignalementsAdminController controller;

  @BeforeEach
  void setUp() {
    service = mock(SignalementsAdminService.class);
    etablis = mock(SignalementsEtablisService.class);
    controller = new SignalementsAdminController(service, etablis);
  }

  @Test
  void lister_appelNominal_delegueAuService() {
    when(service.lister(VueSignalements.TRAITES, 0))
        .thenReturn(
            new ReponseSignalements(
                List.of(), 0, 1, 0, new ReponseSignalements.Totaux(0, 0, 0), List.of()));

    final ResponseEntity<ReponseSignalements> reponse =
        controller.lister(VueSignalements.TRAITES, 0);

    assertEquals(200, reponse.getStatusCode().value());
    verify(service).lister(VueSignalements.TRAITES, 0);
  }

  @Test
  void ecarter_signalementInconnuOuDejaResolu_retourne404() {
    when(service.ecarter(1L, "motif")).thenReturn(false);

    final ResponseEntity<Map<String, Object>> reponse =
        controller.ecarter(1L, new RequeteMotif("motif"));

    assertEquals(404, reponse.getStatusCode().value());
  }

  @Test
  void ecarter_nominal_retourne200() {
    when(service.ecarter(1L, "motif")).thenReturn(true);

    final ResponseEntity<Map<String, Object>> reponse =
        controller.ecarter(1L, new RequeteMotif("motif"));

    assertEquals(200, reponse.getStatusCode().value());
  }

  @Test
  void accepterContamination_uuidInvalide_retourne400() {
    assertEquals(400, controller.accepterContamination("pas-un-uuid").getStatusCode().value());
  }

  @Test
  void declarerSallesDistinctes_aucunSignalement_retourne404() {
    final java.util.UUID id = java.util.UUID.randomUUID();
    org.mockito.Mockito.when(etablis.declarerSallesDistinctes(id)).thenReturn(false);

    assertEquals(404, controller.declarerSallesDistinctes(id.toString()).getStatusCode().value());
  }
}
