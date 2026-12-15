/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import fr.strapontin.web.admin.LogAdminService;
import fr.strapontin.web.config.ConfigService;
import java.util.Objects;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.security.config.annotation.web.configurers.ExceptionHandlingConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.annotation.web.configurers.RequestCacheConfigurer;
import org.springframework.security.config.annotation.web.configurers.SessionManagementConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.security.web.savedrequest.NullRequestCache;

/**
 * Configuration Spring Security 7 pour le mode SPA Vue 3
 * (détail : CLAUDE.md, Authentification).
 * @since 2.0.0
 * @author Kwaite
 */
@Configuration
@EnableWebSecurity
public class SecurityConfiguration {

  // Endpoints des scripts et modules du serveur : chacun contrôle son secret
  // partagé (JetonInterne).
  private static final String[] ROUTES_INTERNES_POST = {
    "/api/interne/backup-statut", "/api/interne/integrite-statut", "/api/interne/mise-a-jour-statut"
  };

  // Mise à jour du dev sans interface : ces routes et leurs autorisations n'existent
  // que sur le profil dev. Ailleurs, elles répondent 401 comme toute route inconnue.
  private static final String ROUTE_DEMANDE_DEV = "/api/interne/mise-a-jour-demande";
  private static final String ROUTE_ETAT_DEV = "/api/interne/mise-a-jour-etat";

  private final ConfigService configService;
  private final boolean profilDev;

  /**
   * @param configService origine publique ({@link ProtectionCsrfFilter})
   * @param environment profils actifs : les routes du dev exigent {@code dev}
   */
  public SecurityConfiguration(final ConfigService configService, final Environment environment) {
    Objects.requireNonNull(environment, "environment");
    this.configService = configService;
    this.profilDev = environment.acceptsProfiles(Profiles.of("dev"));
  }

  /**
   * @return vrai si les routes de mise à jour du dev sont autorisées
   */
  /* package-private : lu par les tests (même package). */
  boolean estProfilDev() {
    return profilDev;
  }

  /**
   * Chaîne de filtres de sécurité principale (paramètres
   * auto-descriptifs, injectés par Spring).
   * @return la SecurityFilterChain configurée
   * @throws Exception en cas d'erreur de configuration
   */
  // throws Exception imposé par HttpSecurity.build() (SecurityBuilder<O>), pas
  // modifiable.
  @Bean
  @SuppressWarnings("PMD.SignatureDeclareThrowsException")
  /* package-private : Bean Spring, jamais appelé directement hors du
   * conteneur. */
  SecurityFilterChain securityFilterChain(
      final HttpSecurity http,
      final CorrelationIdFilter correlationIdFilter,
      final RateLimitingLoginFilter rateLimitingFilter,
      final BloquerAccesDirectIpFilter bloquerIpFilter,
      final TotpGuardFilter totpGuardFilter,
      final LogAdminService logAdminService)
      throws Exception {
    http.headers(this::configurerHeaders)
        .addFilterBefore(new DureeSessionAbsolueFilter(), SecurityContextHolderFilter.class)
        .addFilterBefore(new LimiteTailleCorpsFilter(), DureeSessionAbsolueFilter.class)
        .addFilterBefore(correlationIdFilter, UsernamePasswordAuthenticationFilter.class)
        .addFilterBefore(bloquerIpFilter, UsernamePasswordAuthenticationFilter.class)
        .addFilterBefore(rateLimitingFilter, UsernamePasswordAuthenticationFilter.class)
        .addFilterAfter(totpGuardFilter, UsernamePasswordAuthenticationFilter.class)
        // Après l'autorisation : un appel non authentifié reste un 401, pas un 403.
        .addFilterAfter(new ProtectionCsrfFilter(configService), AuthorizationFilter.class)
        .authorizeHttpRequests(auth -> configurerAutorisations(auth, profilDev))
        // Jeton CSRF de Spring désactivé : protection assurée par ProtectionCsrfFilter
        // (Fetch Metadata, Origin, en-tête applicatif), sans état côté serveur.
        .csrf(AbstractHttpConfigurer::disable)
        .sessionManagement(this::configurerSessions)
        .requestCache(SecurityConfiguration::configurerCacheRequetes)
        .exceptionHandling(ex -> configurerExceptions(ex, logAdminService));

    return http.build();
  }

  private void configurerHeaders(final HeadersConfigurer<HttpSecurity> headers) {
    headers
        .httpStrictTransportSecurity(
            hsts -> hsts.maxAgeInSeconds(63_072_000).includeSubDomains(true))
        .referrerPolicy(
            referrer ->
                referrer.policy(
                    ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
        .contentSecurityPolicy(
            csp ->
                csp.policyDirectives(
                    "default-src 'none';"
                        + " script-src 'self';"
                        + " style-src 'self';"
                        + " img-src 'self' data:;"
                        + " font-src 'self';"
                        + " connect-src 'self';"
                        + " manifest-src 'self';"
                        + " worker-src 'self';"
                        + " frame-ancestors 'none';"
                        + " object-src 'none';"
                        + " base-uri 'self';"
                        + " form-action 'self'"))
        .addHeaderWriter(new StaticHeadersWriter("X-Robots-Tag", "noindex, nofollow"))
        .addHeaderWriter(
            new StaticHeadersWriter(
                "Permissions-Policy", "camera=(), microphone=(), geolocation=(), payment=()"));
  }

  /**
   * Règles d'accès, dans l'ordre où Spring les évalue : accès libre,
   * routes du seul profil dev, puis protection de tout le reste.
   *
   * @param auth registre des règles
   * @param profilDev vrai sur le profil {@code dev}
   */
  /* package-private : les tests contrôlent la vraie chaîne d'autorisations. */
  static void configurerAutorisations(
      final AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          auth,
      final boolean profilDev) {
    autoriserSansSession(auth);
    if (profilDev) {
      auth.requestMatchers(HttpMethod.POST, ROUTE_DEMANDE_DEV).permitAll();
      auth.requestMatchers(HttpMethod.GET, ROUTE_ETAT_DEV).permitAll();
    }
    proteger(auth);
  }

  private static void autoriserSansSession(
      final AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          auth) {
    auth.requestMatchers(
            "/assets/**",
            "/images/**",
            "/icons/**",
            "/favicon.ico",
            "/robots.txt",
            "/manifest.json",
            "/sw.js",
            "/offline.html",
            "/offline-fallback.js",
            "/index.html")
        .permitAll()
        .requestMatchers(HttpMethod.GET, "/api/push")
        .permitAll()
        .requestMatchers(HttpMethod.GET, "/api/incident")
        .permitAll()
        .requestMatchers("/actuator/health")
        .permitAll()
        .requestMatchers(
            "/api/auth/login",
            "/api/auth/forgot-password",
            "/api/auth/forgot-username",
            "/api/auth/reset-password",
            "/api/auth/type-token")
        .permitAll()
        .requestMatchers(
            "/login", "/forgot-password", "/forgot-username", "/reset-password", "/setup")
        .permitAll()
        .requestMatchers("/api/setup")
        .permitAll()
        .requestMatchers(HttpMethod.POST, "/api/webhooks/resend")
        .permitAll()
        // Les pages d'authentification rapportent aussi leurs erreurs : le contrôleur borne le
        // volume d'un appel sans session.
        .requestMatchers(HttpMethod.POST, "/api/client/erreur")
        .permitAll()
        .requestMatchers(HttpMethod.POST, ROUTES_INTERNES_POST)
        .permitAll();
  }

  private static void proteger(
      final AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry
          auth) {
    auth.requestMatchers(HttpMethod.POST, "/api/auth/totp")
        .authenticated()
        .requestMatchers("/api/admin/**")
        .hasRole("ADMIN")
        .requestMatchers(HttpMethod.POST, "/api/decouverte/fetcher")
        .hasRole("ADMIN")
        .requestMatchers("/api/**")
        .authenticated()
        .anyRequest()
        .authenticated();
  }

  // Aucune requête mémorisée pour la rejouer après connexion : un accès
  // refusé ne crée pas de session persistée.
  /* package-private : contrôlé par les tests (même package). */
  static void configurerCacheRequetes(final RequestCacheConfigurer<HttpSecurity> cache) {
    cache.requestCache(new NullRequestCache());
  }

  private void configurerSessions(final SessionManagementConfigurer<HttpSecurity> session) {
    session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED);
  }

  private void configurerExceptions(
      final ExceptionHandlingConfigurer<HttpSecurity> ex, final LogAdminService logAdminService) {
    ex.authenticationEntryPoint(
            (request, response, authEx) ->
                ReponsesAccesApi.echecAuthentification(request, response, logAdminService))
        .accessDeniedHandler(
            (request, response, accessEx) ->
                ReponsesAccesApi.accesRefuse(request, response, logAdminService));
  }
}
