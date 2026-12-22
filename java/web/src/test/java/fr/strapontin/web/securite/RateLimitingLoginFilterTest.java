/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fr.strapontin.web.admin.LogAdminService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.PrintWriter;
import java.io.StringWriter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

/**
 * Tests unitaires pour {@link RateLimitingLoginFilter}.
 *
 * @since 2.5.0
 * @author Kwaite
 */
class RateLimitingLoginFilterTest {

  private RateLimitingLoginFilter filtre;
  private LogAdminService logAdminService;

  @BeforeEach
  void setUp() {
    logAdminService = mock(LogAdminService.class);
    filtre = new RateLimitingLoginFilter(logAdminService);
  }

  private HttpServletRequest requete(final String methode, final String chemin, final String ip) {
    final HttpServletRequest req = mock(HttpServletRequest.class);
    when(req.getMethod()).thenReturn(methode);
    when(req.getServletPath()).thenReturn(chemin);
    when(req.getRemoteAddr()).thenReturn(ip);
    return req;
  }

  private HttpServletResponse reponse() throws Exception {
    final HttpServletResponse resp = mock(HttpServletResponse.class);
    when(resp.getWriter()).thenReturn(new PrintWriter(new StringWriter()));
    return resp;
  }

  @Test
  void doFilterInternal_requeteGet_passeSansLimite() throws Exception {
    final HttpServletRequest req = requete("GET", "/api/auth/login", "1.2.3.4");
    final HttpServletResponse resp = reponse();
    final FilterChain chain = mock(FilterChain.class);

    filtre.doFilter(req, resp, chain);

    verify(chain).doFilter(req, resp);
  }

  @Test
  void doFilterInternal_urlNonLimitee_passeSansLimite() throws Exception {
    final HttpServletRequest req = requete(HttpMethod.POST.name(), "/api/concerts", "1.2.3.4");
    final HttpServletResponse resp = reponse();
    final FilterChain chain = mock(FilterChain.class);

    filtre.doFilter(req, resp, chain);

    verify(chain).doFilter(req, resp);
  }

  @Test
  void doFilterInternal_loginDansLimite_passeLaRequete() throws Exception {
    final HttpServletRequest req = requete(HttpMethod.POST.name(), "/api/auth/login", "5.6.7.8");
    final HttpServletResponse resp = reponse();
    final FilterChain chain = mock(FilterChain.class);

    filtre.doFilter(req, resp, chain);

    verify(chain).doFilter(req, resp);
    verify(resp, never()).setStatus(429);
  }

  @Test
  void doFilterInternal_resetPasswordDansLimite_passeLaRequete() throws Exception {
    final HttpServletRequest req =
        requete(HttpMethod.POST.name(), "/api/auth/reset-password", "9.10.11.12");
    final HttpServletResponse resp = reponse();
    final FilterChain chain = mock(FilterChain.class);

    filtre.doFilter(req, resp, chain);

    verify(chain).doFilter(req, resp);
    verify(resp, never()).setStatus(429);
  }

  @Test
  void doFilterInternal_loginDepasse15Tentatives_retourne429() throws Exception {
    final FilterChain chain = mock(FilterChain.class);
    final String ip = "10.0.0.1";

    for (int i = 0; i < 15; i++) {
      final HttpServletRequest req = requete(HttpMethod.POST.name(), "/api/auth/login", ip);
      final HttpServletResponse resp = reponse();
      filtre.doFilter(req, resp, chain);
    }

    final HttpServletRequest req16 = requete(HttpMethod.POST.name(), "/api/auth/login", ip);
    final HttpServletResponse resp16 = reponse();
    filtre.doFilter(req16, resp16, chain);

    verify(resp16).setStatus(429);
    verify(chain, times(15)).doFilter(any(), any());
  }

  @Test
  void doFilterInternal_resetPasswordBucketIndependantDuLogin_n_epuisePasLeBucketLogin()
      throws Exception {
    final FilterChain chain = mock(FilterChain.class);
    final String ip = "10.0.0.2";

    for (int i = 0; i < 15; i++) {
      final HttpServletRequest req =
          requete(HttpMethod.POST.name(), "/api/auth/reset-password", ip);
      final HttpServletResponse resp = reponse();
      filtre.doFilter(req, resp, chain);
    }

    final HttpServletRequest reqLogin = requete(HttpMethod.POST.name(), "/api/auth/login", ip);
    final HttpServletResponse respLogin = reponse();
    filtre.doFilter(reqLogin, respLogin, chain);

    verify(respLogin, never()).setStatus(429);
  }

  @Test
  void reinitialiserLimites_apresEpuisementLoginEtReset_autoriseDeNouveau() throws Exception {
    final FilterChain chain = mock(FilterChain.class);
    final String ip = "10.0.0.9";
    for (int i = 0; i < 15; i++) {
      filtre.doFilter(requete("POST", "/api/auth/login", ip), reponse(), chain);
    }
    for (int i = 0; i < 30; i++) {
      filtre.doFilter(requete("POST", "/api/auth/reset-password", ip), reponse(), chain);
    }

    filtre.reinitialiserLimites();

    final HttpServletResponse respLogin = reponse();
    filtre.doFilter(requete("POST", "/api/auth/login", ip), respLogin, chain);
    final HttpServletResponse respReset = reponse();
    filtre.doFilter(requete("POST", "/api/auth/reset-password", ip), respReset, chain);
    verify(respLogin, never()).setStatus(429);
    verify(respReset, never()).setStatus(429);
  }

  @Test
  void doFilter_identifiantOublieAuDelaDeQuinzeDemandes_retourne429() throws Exception {
    final FilterChain chain = mock(FilterChain.class);
    final String ip = "10.0.0.31";
    for (int i = 0; i < 15; i++) {
      filtre.doFilter(requete("POST", "/api/auth/forgot-username", ip), reponse(), chain);
    }

    final HttpServletResponse resp = reponse();
    filtre.doFilter(requete("POST", "/api/auth/forgot-username", ip), resp, chain);

    verify(resp).setStatus(429);
  }

  @Test
  void doFilter_secretInterneFauxAResepetition_finitPar429() throws Exception {
    final org.springframework.mock.web.MockHttpServletResponse[] derniere = {null};
    for (int i = 0; i < 25; i++) {
      final var requete =
          new org.springframework.mock.web.MockHttpServletRequest(
              "POST", "/api/interne/backup-statut");
      requete.setServletPath("/api/interne/backup-statut");
      derniere[0] = new org.springframework.mock.web.MockHttpServletResponse();
      filtre.doFilter(
          requete,
          derniere[0],
          (req, rep) -> ((jakarta.servlet.http.HttpServletResponse) rep).setStatus(403));
    }

    org.junit.jupiter.api.Assertions.assertEquals(429, derniere[0].getStatus());
  }
}
