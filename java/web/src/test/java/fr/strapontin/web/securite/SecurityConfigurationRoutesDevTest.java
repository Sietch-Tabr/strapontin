/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;

/**
 * Autorisations de {@link SecurityConfiguration} contrôlées sur la vraie chaîne de sécurité, sans
 * base de données. La protection CSRF de Spring reste active et les POST portent un jeton. Une
 * route refusée l'est avant d'atteindre l'application (403 : aucun point d'entrée dans ce
 * contexte), une route autorisée la traverse (404 : aucun contrôleur). Les routes de mise à jour
 * du dev ne sont autorisées que sur le profil {@code dev} : ailleurs, elles se comportent comme
 * toute route inconnue de l'API, sans tomber dans le repli de l'application (200, accueil).
 *
 * @since 3.2.0
 * @author Kwaite
 */
class SecurityConfigurationRoutesDevTest {

  /** Chaîne de la production : profil dev absent. */
  @Configuration
  @EnableWebSecurity
  static class ChaineSansProfilDev {
    @Bean
    SecurityFilterChain chaine(final HttpSecurity http) {
      return construire(
          http, new SecurityConfiguration(null, new MockEnvironment()).estProfilDev());
    }
  }

  /** Chaîne du dev. */
  @Configuration
  @EnableWebSecurity
  static class ChaineProfilDev {
    @Bean
    SecurityFilterChain chaine(final HttpSecurity http) {
      final MockEnvironment dev = new MockEnvironment();
      dev.setActiveProfiles("dev");
      return construire(http, new SecurityConfiguration(null, dev).estProfilDev());
    }
  }

  private AnnotationConfigWebApplicationContext contexte;

  @BeforeEach
  void viderContexteDeSecurite() {
    SecurityContextHolder.clearContext();
  }

  @AfterEach
  void fermer() {
    if (contexte != null) {
      contexte.close();
    }
  }

  private static SecurityFilterChain construire(final HttpSecurity http, final boolean profilDev) {
    try {
      return http.authorizeHttpRequests(
              auth -> SecurityConfiguration.configurerAutorisations(auth, profilDev))
          .requestCache(SecurityConfiguration::configurerCacheRequetes)
          .build();
    } catch (final Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private MockMvc mvc(final Class<?> configuration) {
    contexte = new AnnotationConfigWebApplicationContext();
    contexte.setServletContext(new MockServletContext());
    contexte.register(configuration);
    contexte.refresh();
    return MockMvcBuilders.webAppContextSetup(contexte).apply(springSecurity()).build();
  }

  private static int statut(final MockMvc mvc, final MockHttpServletRequestBuilder requete)
      throws Exception {
    return mvc.perform(requete).andReturn().getResponse().getStatus();
  }

  private static void assertRefusee(final MockMvc mvc, final MockHttpServletRequestBuilder requete)
      throws Exception {
    assertEquals(403, statut(mvc, requete), requete.toString());
  }

  private static void assertTraverse(final MockMvc mvc, final MockHttpServletRequestBuilder requete)
      throws Exception {
    assertEquals(404, statut(mvc, requete), requete.toString());
  }

  @Test
  void estProfilDev_profilDevActif_estVrai() {
    final MockEnvironment dev = new MockEnvironment();
    dev.setActiveProfiles("dev");

    assertTrue(new SecurityConfiguration(null, dev).estProfilDev());
  }

  @Test
  void estProfilDev_profilProdOuAucunProfil_estFaux() {
    final MockEnvironment prod = new MockEnvironment();
    prod.setActiveProfiles("prod");

    assertFalse(new SecurityConfiguration(null, prod).estProfilDev());
    assertFalse(new SecurityConfiguration(null, new MockEnvironment()).estProfilDev());
  }

  @Test
  void routesDeMiseAJourDuDev_sansProfilDev_sontRefuseesCommeToutesLesRoutesInconnues()
      throws Exception {
    final MockMvc mvc = mvc(ChaineSansProfilDev.class);

    assertRefusee(mvc, get("/api/interne/mise-a-jour-etat"));
    assertRefusee(mvc, post("/api/interne/mise-a-jour-demande").with(csrf()));
    assertRefusee(mvc, get("/api/zzz"));
  }

  @Test
  void routeDeMiseAJourDuDev_sansProfilDevAvecJeton_resteRefusee() throws Exception {
    final MockMvc mvc = mvc(ChaineSansProfilDev.class);

    assertRefusee(mvc, get("/api/interne/mise-a-jour-etat").header("Authorization", "Bearer x"));
  }

  @Test
  void routesDeMiseAJourDuDev_avecProfilDev_traversentLaSecurite() throws Exception {
    final MockMvc mvc = mvc(ChaineProfilDev.class);

    assertTraverse(mvc, get("/api/interne/mise-a-jour-etat"));
    assertTraverse(mvc, post("/api/interne/mise-a-jour-demande").with(csrf()));
  }

  @Test
  void routesDeMiseAJourDuDev_avecProfilDevEtMethodeNonPrevue_restentRefusees() throws Exception {
    final MockMvc mvc = mvc(ChaineProfilDev.class);

    assertRefusee(mvc, post("/api/interne/mise-a-jour-etat").with(csrf()));
    assertRefusee(mvc, get("/api/interne/mise-a-jour-demande"));
  }

  @Test
  void endpointsInternesCommuns_surToutProfil_traversentLaSecurite() throws Exception {
    for (final Class<?> configuration :
        new Class<?>[] {ChaineSansProfilDev.class, ChaineProfilDev.class}) {
      final MockMvc mvc = mvc(configuration);

      assertTraverse(mvc, post("/api/interne/backup-statut").with(csrf()));
      assertTraverse(mvc, post("/api/interne/integrite-statut").with(csrf()));
      assertTraverse(mvc, post("/api/interne/mise-a-jour-statut").with(csrf()));
      contexte.close();
    }
  }

  @Test
  void rapportDErreurClient_sansSession_traverseLaSecurite() throws Exception {
    final MockMvc mvc = mvc(ChaineSansProfilDev.class);

    assertTraverse(mvc, post("/api/client/erreur").with(csrf()));
    assertRefusee(mvc, get("/api/client/erreur"));
  }

  @Test
  void identifiantOublie_sansSession_traverseLaSecurite() throws Exception {
    final MockMvc mvc = mvc(ChaineSansProfilDev.class);

    assertTraverse(mvc, post("/api/auth/forgot-username").with(csrf()));
    assertTraverse(mvc, get("/forgot-username"));
  }

  @Test
  void administrationEtApi_surToutProfil_restentProtegees() throws Exception {
    for (final Class<?> configuration :
        new Class<?>[] {ChaineSansProfilDev.class, ChaineProfilDev.class}) {
      final MockMvc mvc = mvc(configuration);

      assertRefusee(mvc, get("/api/admin/mise-a-jour"));
      assertRefusee(mvc, get("/api/admin/jobs"));
      assertRefusee(mvc, get("/api/spectacles"));
      contexte.close();
    }
  }

  // Anonyme et compte simple reçoivent le même refus : seul ce test voit la règle de rôle.
  @Test
  void administration_compteSimpleConnecte_estRefuseEtAdminAccepte() throws Exception {
    final MockMvc mvc = mvc(ChaineSansProfilDev.class);

    assertRefusee(mvc, get("/api/admin/jobs").with(user("u").roles("USER")));
    assertRefusee(mvc, post("/api/admin/jobs").with(csrf()).with(user("u").roles("USER")));
    assertTraverse(mvc, get("/api/admin/jobs").with(user("a").roles("ADMIN")));
  }

  @Test
  void session_accesNonAuthentifie_neCreeAucuneSession() throws Exception {
    final MockMvc mvc = mvc(ChaineSansProfilDev.class);

    final var resultat = mvc.perform(get("/api/session")).andReturn();

    assertEquals(403, resultat.getResponse().getStatus());
    assertNull(resultat.getRequest().getSession(false));
    assertNull(resultat.getResponse().getHeader("Set-Cookie"));
  }
}
