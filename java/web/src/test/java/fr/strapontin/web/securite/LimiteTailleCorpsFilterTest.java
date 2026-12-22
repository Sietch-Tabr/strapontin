/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class LimiteTailleCorpsFilterTest {

  private final LimiteTailleCorpsFilter filtre = new LimiteTailleCorpsFilter();

  private static MockHttpServletRequest requete(final String chemin, final byte[] corps) {
    final MockHttpServletRequest requete = new MockHttpServletRequest("POST", chemin);
    requete.setServletPath(chemin);
    requete.setContent(corps);
    return requete;
  }

  @Test
  void doFilter_corpsAnnonceTropGrand_repond413SansAppelerLaSuite() throws Exception {
    final MockHttpServletRequest requete =
        requete(
            "/api/auth/forgot-password", new byte[(int) LimiteTailleCorpsFilter.LIMITE_DEFAUT + 1]);
    final MockHttpServletResponse reponse = new MockHttpServletResponse();
    final FilterChain chaine = mock(FilterChain.class);

    filtre.doFilter(requete, reponse, chaine);

    assertEquals(413, reponse.getStatus());
    assertTrue(reponse.getContentAsString().contains("erreur"));
    verify(chaine, never()).doFilter(any(), any());
  }

  @Test
  void doFilter_corpsDansLaLimite_traverseLeFiltre() throws Exception {
    final MockHttpServletRequest requete = requete("/api/auth/login", new byte[1000]);
    final MockHttpServletResponse reponse = new MockHttpServletResponse();
    final FilterChain chaine = mock(FilterChain.class);

    filtre.doFilter(requete, reponse, chaine);

    verify(chaine).doFilter(any(HttpServletRequest.class), any());
    assertEquals(200, reponse.getStatus());
  }

  @Test
  void doFilter_corpsSansTailleAnnoncee_estCoupeALaLimite() throws Exception {
    final MockHttpServletRequest requete =
        requete("/api/auth/login", new byte[(int) LimiteTailleCorpsFilter.LIMITE_DEFAUT + 10]);
    // Taille annoncée masquée : le corps est lu en flux, sans Content-Length.
    final HttpServletRequest sansTaille =
        new HttpServletRequestWrapper(requete) {
          @Override
          public long getContentLengthLong() {
            return -1;
          }
        };
    final AtomicBoolean suiteAppelee = new AtomicBoolean();
    final FilterChain chaine =
        (req, rep) -> {
          suiteAppelee.set(true);
          assertThrows(
              IOException.class, () -> ((HttpServletRequest) req).getInputStream().readAllBytes());
        };

    filtre.doFilter(sansTaille, new MockHttpServletResponse(), chaine);

    assertTrue(suiteAppelee.get());
  }

  @Test
  void limitePour_importDePreferences_estPlusLargueQueLeDefaut() {
    assertEquals(
        LimiteTailleCorpsFilter.LIMITE_IMPORT,
        LimiteTailleCorpsFilter.limitePour("/api/preferences/importer"));
    assertEquals(
        LimiteTailleCorpsFilter.LIMITE_DEFAUT,
        LimiteTailleCorpsFilter.limitePour("/api/auth/login"));
  }
}
