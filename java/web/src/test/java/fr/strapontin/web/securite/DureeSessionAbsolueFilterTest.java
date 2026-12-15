/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class DureeSessionAbsolueFilterTest {

  private final DureeSessionAbsolueFilter filtre = new DureeSessionAbsolueFilter();

  private HttpSession executer(final long creationMs) throws Exception {
    final HttpServletRequest requete = mock(HttpServletRequest.class);
    final HttpSession session = mock(HttpSession.class);
    when(requete.getSession(false)).thenReturn(session);
    when(session.getCreationTime()).thenReturn(creationMs);
    final FilterChain chaine = mock(FilterChain.class);
    final HttpServletResponse reponse = mock(HttpServletResponse.class);

    filtre.doFilter(requete, reponse, chaine);

    verify(chaine).doFilter(requete, reponse);
    return session;
  }

  @Test
  void doFilter_sessionDeQuatreVingtOnzeJours_estInvalidee() throws Exception {
    final long creation =
        Instant.now()
            .minus(DureeSessionAbsolueFilter.DUREE_MAX)
            .minusSeconds(86_400)
            .toEpochMilli();

    verify(executer(creation)).invalidate();
  }

  @Test
  void doFilter_sessionRecente_resteOuverte() throws Exception {
    final long creation = Instant.now().minusSeconds(3600).toEpochMilli();

    verify(executer(creation), never()).invalidate();
  }

  @Test
  void estTropAncienne_deuxCotesDeLaLimite_distingueLesDeux() {
    final long limite = Instant.now().minus(DureeSessionAbsolueFilter.DUREE_MAX).toEpochMilli();

    assertTrue(DureeSessionAbsolueFilter.estTropAncienne(limite - 60_000));
    assertFalse(DureeSessionAbsolueFilter.estTropAncienne(limite + 60_000));
  }
}
