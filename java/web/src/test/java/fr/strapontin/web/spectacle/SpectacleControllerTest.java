/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.spectacle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fr.strapontin.web.concert.FiltreConcerts;
import fr.strapontin.web.securite.UtilisateurDetails;
import java.util.List;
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
 * Tests unitaires de {@link SpectacleController}.
 *
 * @since 2.6.6
 * @author Kwaite
 */
@ExtendWith(MockitoExtension.class)
class SpectacleControllerTest {

  @Mock private SpectacleService spectacleService;

  private SpectacleController controller;
  private Authentication auth;

  @BeforeEach
  void setUp() {
    controller = new SpectacleController(spectacleService);
    auth = mock(Authentication.class);
  }

  private void stubPrincipal() {
    final UtilisateurDetails ud =
        new UtilisateurDetails("user-1", "kwaite", "k@test.fr", "", "user", false, false, false);
    when(auth.getPrincipal()).thenReturn(ud);
  }

  @Test
  void listerSpectacles_userIdFourni_delegueAuService() {
    stubPrincipal();
    final ReponseSpectacles attendu =
        new ReponseSpectacles(List.of(), 0, 1, 0, List.of(), List.of(), List.of(), true, 0, false);
    when(spectacleService.listerSpectacles(eq("user-1"), any(FiltreConcerts.class)))
        .thenReturn(attendu);

    final ResponseEntity<ReponseSpectacles> rep =
        controller.listerSpectacles(
            new FiltreConcerts(
                "q", "2026-05", "Pop", "concert", "date", 0, false, false, null, null, null),
            auth);

    assertEquals(HttpStatus.OK, rep.getStatusCode());
    assertSame(attendu, rep.getBody());
  }

  @Test
  void modifierMatch_appelNominal_delegueAuService() {
    stubPrincipal();
    final String concertId = "0f8b6c1e-3b0a-4c55-9a1e-2d7c4b8a9f10";
    controller.modifierMatch(concertId, new RequeteMasque(true), auth);

    verify(spectacleService).modifierMatch("user-1", concertId, true);
  }

  @Test
  void masquerArtiste_artisteIdManquant_retourne400SansDelegation() {
    final ResponseEntity<?> rep = controller.masquerArtiste(new RequeteMasquerArtiste(null), auth);

    assertEquals(HttpStatus.BAD_REQUEST, rep.getStatusCode());
    verify(spectacleService, never()).masquerArtiste(any(), any());
  }

  @Test
  void masquerArtiste_artisteIdInvalide_retourne400SansDelegation() {
    final ResponseEntity<?> rep =
        controller.masquerArtiste(new RequeteMasquerArtiste("pas-un-uuid"), auth);

    assertEquals(HttpStatus.BAD_REQUEST, rep.getStatusCode());
    verify(spectacleService, never()).masquerArtiste(any(), any());
  }

  @Test
  void masquerArtiste_artisteIdValide_delegueAuService() {
    stubPrincipal();
    final UUID artisteId = UUID.fromString("00000000-0000-0000-0000-000000000001");

    final ResponseEntity<?> rep =
        controller.masquerArtiste(new RequeteMasquerArtiste(artisteId.toString()), auth);

    assertEquals(HttpStatus.OK, rep.getStatusCode());
    verify(spectacleService).masquerArtiste("user-1", artisteId);
  }

  @Test
  void demasquerArtiste_artisteIdManquant_retourne400SansDelegation() {
    final ResponseEntity<?> rep =
        controller.demasquerArtiste(new RequeteMasquerArtiste(null), auth);

    assertEquals(HttpStatus.BAD_REQUEST, rep.getStatusCode());
    verify(spectacleService, never()).demasquerArtiste(any(), any());
  }

  @Test
  void demasquerArtiste_artisteIdValide_delegueAuService() {
    stubPrincipal();
    final UUID artisteId = UUID.fromString("00000000-0000-0000-0000-000000000002");

    final ResponseEntity<?> rep =
        controller.demasquerArtiste(new RequeteMasquerArtiste(artisteId.toString()), auth);

    assertEquals(HttpStatus.OK, rep.getStatusCode());
    verify(spectacleService).demasquerArtiste("user-1", artisteId);
  }
}
