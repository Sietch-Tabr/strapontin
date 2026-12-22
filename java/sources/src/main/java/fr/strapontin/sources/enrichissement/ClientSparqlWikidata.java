/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.enrichissement;

import fr.strapontin.core.CadenceurAppels;
import fr.strapontin.core.JsonExterne;
import fr.strapontin.sources.http.CadenceurAppelsMemoire;
import fr.strapontin.sources.http.ClientHttpFactory;
import fr.strapontin.sources.http.IdentiteHttp;
import fr.strapontin.sources.http.TypesJson;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.UnknownContentTypeException;

/**
 * Client SPARQL Wikidata partagé entre {@link WikidataSalleSource} et
 * {@link WikidataArtisteSource} : User-Agent obligatoire, timeout 60s,
 * retry 429 (Retry-After + backoff) et erreurs transitoires 502/503/
 * content-type inattendu (×3).
 * @since 2.6.0
 * @author Kwaite
 */
final class ClientSparqlWikidata {

  private static final long ATTENTE_MAX_SECONDES = 120;
  private static final Logger LOG = LoggerFactory.getLogger(ClientSparqlWikidata.class);

  /* package-private : réutilisée par WikidataSalleSource/WikidataArtisteSource
   * (même package). */
  static final String BASE_URL = "https://query-next.wikidata.org/sparql";

  /* package-private : libellé de ?item en français, à défaut en anglais
   * (un OPTIONAL par langue : la forme IN sur LANG ne répond pas sur QLever). */
  static final String LIBELLE_FR_EN =
      """
            OPTIONAL { ?item rdfs:label ?libelleFr . FILTER(LANG(?libelleFr) = "fr") }
            OPTIONAL { ?item rdfs:label ?libelleEn . FILTER(LANG(?libelleEn) = "en") }
            BIND(COALESCE(?libelleFr, ?libelleEn) AS ?itemLabel)
      """;

  /* package-private : commune actuelle (code INSEE P374, déclaration sans
   * date de fin) de ?item et son code postal, hors arrondissement municipal.
   * Libellé lié par branche : non lié, il parcourait toute la base. */
  static final String MOTIF_COMMUNE =
      """
            OPTIONAL { ?item p:P131 ?declarationDirecte . ?declarationDirecte ps:P131 ?communeDirecte .
              FILTER NOT EXISTS { ?declarationDirecte pq:P582 [] }
              FILTER NOT EXISTS { ?declarationDirecte wikibase:rank wikibase:DeprecatedRank }
              ?communeDirecte wdt:P374 [] .
              FILTER NOT EXISTS { ?communeDirecte wdt:P31 wd:Q702842 }
              ?communeDirecte rdfs:label ?libelleDirect . FILTER(LANG(?libelleDirect) = "fr")
              OPTIONAL { ?communeDirecte wdt:P281 ?cpDirect } }
            OPTIONAL { ?item p:P131 ?declarationParent . ?declarationParent ps:P131 ?parent .
              FILTER NOT EXISTS { ?declarationParent pq:P582 [] }
              FILTER NOT EXISTS { ?declarationParent wikibase:rank wikibase:DeprecatedRank }
              ?parent wdt:P131 ?communeAncetre .
              ?communeAncetre wdt:P374 [] .
              FILTER NOT EXISTS { ?communeAncetre wdt:P31 wd:Q702842 }
              ?communeAncetre rdfs:label ?libelleAncetre . FILTER(LANG(?libelleAncetre) = "fr")
              OPTIONAL { ?communeAncetre wdt:P281 ?cpAncetre } }
            BIND(COALESCE(?libelleDirect, ?libelleAncetre) AS ?communeLabel)
            BIND(COALESCE(?cpDirect, ?cpAncetre) AS ?cp)
      """;

  /**
   * 502 (nginx en amont de l'endpoint SPARQL) et un content-type inattendu
   * (application/octet- stream au lieu de application/sparql-results+json —
   * constaté en production, réponse vraisemblablement tronquée ou mal formée
   * par un proxy intermédiaire) partagent le même caractère transitoire que 503
   * : un simple retry les résout la plupart du temps.
   */
  private static final int RETRY_TRANSITOIRE_MAX = 3;

  private static final int RETRY_TOTAL_MAX = 5;
  private static final Duration TIMEOUT_LECTURE = Duration.ofSeconds(60);

  /**
   * espacement proactif entre appels — le retry réactif sur 429
   * (Retry-After 120s constaté) a fait perdre ~4 des 5 minutes d'un cycle
   * nocturne. Aucune politique de rate-limit publiée par Wikidata pour
   * l'endpoint SPARQL ; valeur calibrée empiriquement, sans contrainte de temps
   * réel (cycle nocturne unique). 2 s laissait un 429 par cycle de découverte
   * (requêtes lourdes, budget de temps de calcul par IP partagé avec la prod).
   */
  private static final int DELAI_MIN_ENTRE_APPELS_MS = 4000;

  private static final Pattern MOTIF_Q_ID = Pattern.compile("^Q[0-9]+$");
  // P625 en WKT « Point(lon lat) » sur Blazegraph, « POINT(lon lat) » sur QLever
  // (longitude puis latitude).
  private static final Pattern COORDONNEES_WKT =
      Pattern.compile("(?i)Point\\(([-\\d.]+)\\s+([-\\d.]+)\\)");

  private final RestClient restClient;
  private final IdentiteHttp identite;
  private final fr.strapontin.core.CompteurBilanFetch compteurBilan =
      new fr.strapontin.core.CompteurBilanFetch();
  private final CadenceurAppels cadenceur = new CadenceurAppelsMemoire(DELAI_MIN_ENTRE_APPELS_MS);
  private final RechercheEntitesWikidata recherche;
  // Fin et durée des requêtes de la dernière minute (situe un 429 dans le budget).
  private final ReentrantLock verrouRequetes = new ReentrantLock();
  private final Deque<long[]> requetesRecentes = new ArrayDeque<>();

  /**
   * Crée un client avec un RestClient par défaut (timeout connexion 5s, lecture
   * 60s).
   *
   * @param identite identité déclarée à Wikidata
   */
  /* package-private : instancié par les sources Wikidata (même package). */
  ClientSparqlWikidata(final IdentiteHttp identite) {
    this(construireRestClientParDefaut(), identite);
  }

  /**
   * Crée un client avec un RestClient personnalisé (injection de test).
   *
   * @param restClient client HTTP à utiliser
   * @param identite identité déclarée à Wikidata
   */
  /* package-private : injection de test (RestClient personnalisé). */
  ClientSparqlWikidata(final RestClient restClient, final IdentiteHttp identite) {
    this.restClient = restClient;
    this.identite = identite;
    this.recherche = new RechercheEntitesWikidata(restClient, identite, compteurBilan);
  }

  private static RestClient construireRestClientParDefaut() {
    return RestClient.builder()
        .requestFactory(
            ClientHttpFactory.creerRequestFactory(Duration.ofSeconds(5), TIMEOUT_LECTURE))
        .build();
  }

  private Map<String, Object> effectuerRequete(final String sparql) {
    return restClient
        .post()
        .uri(BASE_URL)
        .header("User-Agent", identite.userAgent())
        .header("Accept", "application/sparql-results+json")
        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
        .body("query=" + URLEncoder.encode(sparql, StandardCharsets.UTF_8))
        .retrieve()
        .body(TypesJson.TABLE);
  }

  // Type de l'exception d'origine : le message d'une requête annulée au
  // délai de lecture est opaque (« get », « Request cancelled »).
  private static String causeRacine(final Throwable erreur) {
    Throwable cause = erreur;
    while (cause.getCause() != null) {
      cause = cause.getCause();
    }
    return cause.getClass().getSimpleName();
  }

  /**
   * Exécute une requête SPARQL avec retry sur 429 (Retry-After +
   * backoff) et 503 (×3). Retourne une map vide si toutes les
   * tentatives échouent (traité comme une absence de résultat).
   * @param sparql corps de la requête SPARQL
   * @return corps JSON désérialisé, ou une map vide en cas d'échec
   */
  /* package-private : appelé par WikidataSalleSource/WikidataArtisteSource
   * (même package). */
  // Frontière d'une API externe : repli journalisé, cycle non interrompu.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  Map<String, Object> executer(final String sparql) {
    // Un appel logique compte pour un seul executer, retries internes compris :
    // seul un échec définitif est une erreur du bilan de panne.
    compteurBilan.enregistrerAppel();
    cadenceur.attendre();
    int tentative = 0;
    int tentativesTransitoires = 0;
    while (tentative < RETRY_TOTAL_MAX) {
      tentative++;
      try {
        final Map<String, Object> resultat = effectuerEtMesurer(sparql);
        cadenceur.apaiser();
        return resultat != null ? resultat : Map.of();
      } catch (HttpClientErrorException.TooManyRequests e) {
        final long attenteMs =
            extraireRetryAfterMs(e.getResponseHeaders()).orElse(1000L << tentative);
        LOG.warn(
            "Wikidata 429 — attente {} ms avant retry ; dernière minute : {}",
            attenteMs,
            consommationRecente());
        cadenceur.ralentir();
        dormir(attenteMs);
      } catch (HttpServerErrorException.ServiceUnavailable
          | HttpServerErrorException.BadGateway
          | UnknownContentTypeException e) {
        tentativesTransitoires++;
        if (tentativesTransitoires >= RETRY_TRANSITOIRE_MAX) {
          LOG.warn(
              "Wikidata erreur transitoire après {} tentatives, abandon : {}",
              RETRY_TRANSITOIRE_MAX,
              e.getMessage());
          compteurBilan.enregistrerErreur();
          return Map.of();
        }
        dormir(1000L * tentativesTransitoires);
      } catch (Exception e) {
        compteurBilan.enregistrerErreur();
        LOG.warn("Wikidata SPARQL erreur ({}) : {}", causeRacine(e), e.getMessage());
        return Map.of();
      }
    }
    compteurBilan.enregistrerErreur();
    LOG.warn("Wikidata SPARQL abandon après {} tentatives", RETRY_TOTAL_MAX);
    return Map.of();
  }

  /**
   * Candidats d'une découverte par nom (recherche d'entités de Wikidata).
   * @param nom nom recherché
   * @param limite nombre maximal de candidats
   * @return identifiants Q, vide en cas de panne ou sans résultat
   */
  /* package-private : appelé par les sources de découverte (même package). */
  List<String> rechercherEntites(final String nom, final int limite) {
    return recherche.rechercher(nom, limite);
  }

  /**
   * @return identifiants Q des entités portant exactement ce nom
   */
  /* package-private : appelé par WikidataArtisteSource (même package). */
  List<String> rechercherEntitesNommees(final String nom, final int limite) {
    return recherche.rechercherNommes(nom, limite);
  }

  /**
   * Retourne le bilan agrégé des appels SPARQL depuis le dernier
   * prélèvement et remet les compteurs à zéro — une instance par
   * source (non partagée), chacune prélève son propre bilan.
   * @return le bilan depuis le dernier prélèvement
   */
  /* package-private : appelé par WikidataSalleSource/WikidataArtisteSource
   * (même package). */
  fr.strapontin.core.BilanFetch preleverBilan() {
    return compteurBilan.preleverBilan();
  }

  /**
   * Bindings d'une réponse de découverte de salle ; une réponse réussie sans
   * résultat est comptée au bilan (une map vide est un échec déjà compté).
   * @param data réponse de {@link #executer}
   * @return les bindings, vide si aucun
   */
  /* package-private : appelé par WikidataSalleDecouverte (même package). */
  List<Map<String, Object>> bindingsDeDecouverte(final Map<String, Object> data) {
    final List<Map<String, Object>> bindings = extraireBindings(data);
    if (bindings.isEmpty() && !data.isEmpty()) {
      compteurBilan.enregistrerReponseVide();
    }
    return bindings;
  }

  /* package-private : visibilité élargie pour ClientSparqlWikidataTest. */
  static Optional<Long> extraireRetryAfterMs(final HttpHeaders headers) {
    if (headers == null) {
      return Optional.empty();
    }
    final String valeur = headers.getFirst("Retry-After");
    if (valeur == null) {
      return Optional.empty();
    }
    try {
      // Borné : l'en-tête d'un tiers ne doit pas endormir un job pendant des heures.
      return Optional.of(Math.clamp(Long.parseLong(valeur), 0, ATTENTE_MAX_SECONDES) * 1000);
    } catch (NumberFormatException e) {
      return Optional.empty();
    }
  }

  private Map<String, Object> effectuerEtMesurer(final String sparql) {
    final long debut = System.currentTimeMillis();
    try {
      return effectuerRequete(sparql);
    } finally {
      final long fin = System.currentTimeMillis();
      verrouRequetes.lock();
      try {
        requetesRecentes.addLast(new long[] {fin, fin - debut});
        purgerAnciennes(fin);
      } finally {
        verrouRequetes.unlock();
      }
    }
  }

  private void purgerAnciennes(final long maintenant) {
    while (!requetesRecentes.isEmpty() && maintenant - requetesRecentes.peekFirst()[0] > 60_000) {
      requetesRecentes.removeFirst();
    }
  }

  /**
   * Requêtes et durée cumulée sur la dernière minute (budget de 60 s par
   * minute et par client).
   */
  /* package-private */
  String consommationRecente() {
    verrouRequetes.lock();
    try {
      purgerAnciennes(System.currentTimeMillis());
      long cumul = 0;
      for (final long[] requete : requetesRecentes) {
        cumul += requete[1];
      }
      return requetesRecentes.size() + " requête(s), " + cumul + " ms de traitement";
    } finally {
      verrouRequetes.unlock();
    }
  }

  private static void dormir(final long ms) {
    try {
      Thread.sleep(ms);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  /**
   * Extrait la valeur d'une variable SPARQL dans un binding de résultat.
   *
   * @param binding binding JSON d'une ligne de résultat
   * @param cle nom de la variable SPARQL
   * @return valeur textuelle, ou null si absente
   */
  /* package-private : appelé par WikidataSalleSource/WikidataArtisteSource
   * (même package). */
  static String valeurBinding(final Map<String, Object> binding, final String cle) {
    final Map<String, Object> valeur = JsonExterne.tableOuNull(binding.get(cle));
    return valeur != null ? (String) valeur.get("value") : null;
  }

  /**
   * Extrait la liste des bindings d'une réponse SPARQL JSON — partagé entre
   * {@link WikidataSalleSource} et {@link WikidataArtisteSource} , jusqu'ici
   * dupliqué à l'identique dans les deux classes.
   *
   * @param data réponse JSON désérialisée d'une requête SPARQL
   * @return la liste des bindings, vide si absente
   */
  /* package-private : appelé par WikidataSalleSource/WikidataArtisteSource
   * (même package). */
  static List<Map<String, Object>> extraireBindings(final Map<String, Object> data) {
    final Map<String, Object> results = JsonExterne.tableOuNull(data.get("results"));
    if (results == null) {
      return List.of();
    }
    final List<Map<String, Object>> bindings = JsonExterne.listeOuNull(results.get("bindings"));
    return bindings != null ? bindings : List.of();
  }

  /**
   * Échappe une chaîne pour un littéral SPARQL entre guillemets doubles —
   * l'antislash est échappé avant le guillemet, sinon le {@code \"}
   * produit serait lui-même ré-échappé.
   * @param texte la chaîne à insérer dans le littéral
   * @return la chaîne échappée
   */
  /* package-private : appelé par WikidataSalleSource/WikidataArtisteSource
   * (même package). */
  static String echapperLitteral(final String texte) {
    return texte
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
        .replace("\r", "\\r");
  }

  /**
   * Vérifie qu'une chaîne est un Q-ID Wikidata valide, avant concaténation
   * nue dans une clause {@code VALUES} — contrairement à {@link
   * #echapperLitteral}, qui ne protège que les littéraux entre guillemets.
   * @param qId identifiant à vérifier
   * @return {@code true} si le format est un Q-ID valide
   */
  /* package-private : appelé par WikidataSalleSource/WikidataArtisteSource
   * (même package). */
  static boolean estQIdValide(final String qId) {
    return qId != null && MOTIF_Q_ID.matcher(qId).matches();
  }

  /**
   * Parse une valeur WKT Wikidata (tableau et non collection : null veut dire
   * absent).
   *
   * @param wkt valeur du binding {@code ?coord}, ou {@code null}
   *
   * @return {@code [longitude, latitude]}, ou {@code null}
   */
  @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull")
  /* package-private : appelé par WikidataSalleSource/WikidataArtisteSource
   * (même package). */
  static double[] parserCoordonnees(final String wkt) {
    if (wkt == null) {
      return null;
    }
    final Matcher matcher = COORDONNEES_WKT.matcher(wkt);
    if (!matcher.find()) {
      return null;
    }
    try {
      return new double[] {
        Double.parseDouble(matcher.group(1)), Double.parseDouble(matcher.group(2))
      };
    } catch (NumberFormatException e) {
      return null;
    }
  }
}
