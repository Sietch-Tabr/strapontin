/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.sites;

import fr.strapontin.core.LectureBornee;
import fr.strapontin.sources.http.ClientHttpFactory;
import fr.strapontin.sources.http.ConstantesSources;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

/**
 * Lecture polie des pages publiques d'un site de salle : {@code
 * User-Agent} de robot honnête, {@code robots.txt} respecté, délai entre
 * deux requêtes. Un site qui refuse l'accès (429, 403) n'est pas relancé
 * dans le même passage.
 * @since 3.0.6
 * @author Kwaite
 */
public class ClientSiteSalle {

  private static final Logger LOG = LoggerFactory.getLogger(ClientSiteSalle.class);

  /**
   * Jeton d'agent cherché dans les groupes {@code User-agent} de {@code robots.txt}.
   */
  private static final String AGENT_ROBOTS = "strapontinbot";

  // Un bean vit des semaines : un robots.txt modifié doit finir par être relu.
  private static final Duration VALIDITE_ROBOTS = Duration.ofHours(12);

  private static final int REDIRECTIONS_MAX = 3;

  private static final Duration DELAI_ENTRE_REQUETES_DEFAUT = Duration.ofSeconds(2);

  private final RestClient restClient;
  private final Duration delaiEntreRequetes;
  private final Map<String, ReglesLues> robotsParHote = new HashMap<>();
  private final InstantSource horloge;
  private boolean premiereRequete = true;
  private Duration delaiActif;
  private final Consumer<Duration> pause;

  private record ReglesLues(RobotsTxt regles, Instant lues) {}

  /** Client de production : délai de deux secondes entre deux requêtes. */
  public ClientSiteSalle() {
    this(
        RestClient.builder()
            .defaultHeader("User-Agent", ConstantesSources.USER_AGENT_ROBOT)
            .requestFactory(
                ClientHttpFactory.creerRequestFactory(
                    Duration.ofSeconds(10), Duration.ofSeconds(30)))
            .build(),
        DELAI_ENTRE_REQUETES_DEFAUT);
  }

  /**
   * @param restClient client HTTP (injection de test)
   * @param delaiEntreRequetes pause avant chaque requête après la première
   */
  /* package-private : injection de test (même package). */
  ClientSiteSalle(final RestClient restClient, final Duration delaiEntreRequetes) {
    this(restClient, delaiEntreRequetes, ClientSiteSalle::dormir);
  }

  /* package-private : pause substituable par les tests (même package). */
  ClientSiteSalle(
      final RestClient restClient,
      final Duration delaiEntreRequetes,
      final Consumer<Duration> pause) {
    this(restClient, delaiEntreRequetes, pause, InstantSource.system());
  }

  /* package-private : horloge substituable par les tests (même package). */
  ClientSiteSalle(
      final RestClient restClient,
      final Duration delaiEntreRequetes,
      final Consumer<Duration> pause,
      final InstantSource horloge) {
    this.horloge = Objects.requireNonNull(horloge, "horloge");
    this.pause = Objects.requireNonNull(pause, "pause");
    this.restClient = Objects.requireNonNull(restClient, "restClient");
    this.delaiEntreRequetes = Objects.requireNonNull(delaiEntreRequetes, "delaiEntreRequetes");
    this.delaiActif = delaiEntreRequetes;
  }

  /**
   * Lit une page si le {@code robots.txt} du site l'autorise.
   * @param adresse adresse absolue de la page
   * @return le corps de la réponse
   * @throws IllegalStateException si le robots.txt interdit la page
   */
  public String lire(final String adresse) {
    URI uri = URI.create(adresse);
    for (int redirections = 0; redirections <= REDIRECTIONS_MAX; redirections++) {
      final Reponse reponse = lireSiAutorise(uri);
      if (reponse.redirection() == null) {
        return reponse.corps();
      }
      uri = memeSite(uri, reponse.redirection());
    }
    throw new IllegalStateException("trop de redirections " + adresse);
  }

  private record Reponse(String corps, URI redirection) {}

  private static URI memeSite(final URI origine, final URI redirection) {
    final URI cible = origine.resolve(redirection);
    final boolean memeAcces =
        origine.getPort() == cible.getPort()
            && (origine.getScheme().equalsIgnoreCase(cible.getScheme())
                || "https".equalsIgnoreCase(cible.getScheme()));
    if (!origine.getHost().equalsIgnoreCase(cible.getHost()) || !memeAcces) {
      throw new IllegalStateException("redirection hors du site " + origine);
    }
    return cible;
  }

  private Reponse lireSiAutorise(final URI uri) {
    final RobotsTxt regles = robots(uri);
    if (!regles.autorise(cheminAvecRequete(uri))) {
      throw new IllegalStateException("robots.txt interdit " + uri);
    }
    // Le Crawl-delay du site allonge la pause, jamais ne la raccourcit.
    delaiActif =
        regles.delai().filter(d -> d.compareTo(delaiEntreRequetes) > 0).orElse(delaiEntreRequetes);
    return recuperer(uri);
  }

  private RobotsTxt robots(final URI page) {
    final String hote = page.getScheme() + "://" + page.getAuthority();
    final ReglesLues connu = robotsParHote.get(hote);
    if (connu != null && connu.lues().plus(VALIDITE_ROBOTS).isAfter(horloge.instant())) {
      return connu.regles();
    }
    RobotsTxt regles;
    try {
      regles = RobotsTxt.analyser(contenuRobots(URI.create(hote + "/robots.txt")), AGENT_ROBOTS);
    } catch (HttpClientErrorException e) {
      if (e.getStatusCode().value() == ConstantesSources.STATUT_ACCES_REFUSE
          || e.getStatusCode().value() == ConstantesSources.STATUT_LIMITATION) {
        throw e;
      }
      // Pas de robots.txt (404) : aucune restriction déclarée.
      regles = RobotsTxt.LIBRE;
    }
    robotsParHote.put(hote, new ReglesLues(regles, horloge.instant()));
    return regles;
  }

  private String contenuRobots(final URI adresse) {
    URI uri = adresse;
    for (int redirections = 0; redirections <= REDIRECTIONS_MAX; redirections++) {
      final Reponse reponse = recuperer(uri);
      if (reponse.redirection() == null) {
        return reponse.corps();
      }
      uri = memeSite(uri, reponse.redirection());
    }
    throw new IllegalStateException("trop de redirections " + adresse);
  }

  private Reponse recuperer(final URI uri) {
    attendre();
    final Reponse reponse =
        restClient
            .get()
            .uri(uri)
            .exchange((_, resp) -> {
              // Même exceptions que retrieve() : robots.txt absent (404) est un cas attendu.
              if (resp.getStatusCode().is4xxClientError()) {
                throw HttpClientErrorException.create(
                    resp.getStatusCode(), resp.getStatusText(), resp.getHeaders(), null, null);
              }
              if (resp.getStatusCode().isError()) {
                throw HttpServerErrorException.create(
                    resp.getStatusCode(), resp.getStatusText(), resp.getHeaders(), null, null);
              }
              if (resp.getStatusCode().is3xxRedirection()
                  && resp.getHeaders().getLocation() != null) {
                return new Reponse("", resp.getHeaders().getLocation());
              }
              return new Reponse(LectureBornee.texte(resp.getBody(), LectureBornee.MAX_PAGE), null);
            });
    LOG.debug("site de salle lu : {}", uri);
    return reponse;
  }

  private void attendre() {
    if (premiereRequete) {
      premiereRequete = false;
      return;
    }
    pause.accept(delaiActif);
  }

  private static void dormir(final Duration duree) {
    try {
      Thread.sleep(duree);
    } catch (InterruptedException _) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("lecture interrompue");
    }
  }

  private static String cheminAvecRequete(final URI uri) {
    final String chemin =
        uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
    return uri.getRawQuery() == null ? chemin : chemin + "?" + uri.getRawQuery();
  }
}
