/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.enrichissement;

import fr.strapontin.core.CadenceurAppels;
import fr.strapontin.sources.http.ClientHttpFactory;
import fr.strapontin.sources.http.IdentiteHttp;
import fr.strapontin.sources.http.TypesJson;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClient;

/**
 * Client de géocodage Nominatim (OSM), public — réutilisable depuis
 * {@code worker} en dernier recours, contrairement à {@code
 * ClientSparqlWikidata} (interne aux sources Wikidata). Cadencé en
 * interne (1 req/s, {@link #DELAI_MIN_ENTRE_APPELS_MS}).
 * @since 2.9.0
 * @author Kwaite
 */
public final class ClientNominatim {

  private static final Logger LOG = LoggerFactory.getLogger(ClientNominatim.class);

  private static final String BASE_URL = "https://nominatim.openstreetmap.org/search";
  private static final String URL_INVERSE =
      "https://nominatim.openstreetmap.org/reverse?lat={lat}&lon={lon}"
          + "&format=jsonv2&zoom=10&addressdetails=1";
  // « municipality » désigne l'intercommunalité : jamais la commune.
  private static final List<String> CLES_COMMUNE = List.of("city", "town", "village");
  // Département : « FR-51 », « FR-75C » (Paris), « FR-2A », « FR-971 ».
  private static final Pattern DEPARTEMENT_ISO = Pattern.compile("^FR-(2[AB]|\\d{2,3})[A-Z]?$");

  /** Écart minimal entre deux appels, à respecter par tous les processus. */
  public static final long DELAI_MIN_ENTRE_APPELS_MS = 1000;

  // Environ 2 km de côté à nos latitudes : une position publiée peut s'écarter
  // de quelques centaines de mètres de l'objet OSM.
  private static final double DEMI_COTE_ZONE_DEGRES = 0.01;
  private static final int TAILLE_URL_RECHERCHE = 256;

  private final RestClient restClient;
  private final CadenceurAppels cadenceur;
  private final IdentiteHttp identite;

  /**
   * Crée un client dont le cadencement est confié à l'appelant (cadenceur
   * partagé entre processus), avec un RestClient par défaut (timeout connexion
   * 5s, lecture 10s).
   *
   * @param cadenceur limiteur de débit à utiliser
   * @param identite identité déclarée à Nominatim
   */
  public ClientNominatim(final CadenceurAppels cadenceur, final IdentiteHttp identite) {
    this(construireRestClientParDefaut(), cadenceur, identite);
  }

  /**
   * Crée un client avec un RestClient et un cadenceur personnalisés (injection
   * de test).
   *
   * @param restClient client HTTP à utiliser
   * @param cadenceur limiteur de débit à utiliser
   * @param identite identité déclarée à Nominatim
   */
  /* package-private : injection de test (RestClient/CadenceurAppels
   * personnalisés). */
  ClientNominatim(
      final RestClient restClient, final CadenceurAppels cadenceur, final IdentiteHttp identite) {
    this.restClient = restClient;
    this.cadenceur = cadenceur;
    this.identite = identite;
  }

  private static RestClient construireRestClientParDefaut() {
    return RestClient.builder()
        .requestFactory(
            ClientHttpFactory.creerRequestFactory(Duration.ofSeconds(5), Duration.ofSeconds(10)))
        .build();
  }

  /**
   * Coordonnées géographiques d'un lieu géocodé.
   */
  public record Coordonnees(double latitude, double longitude) {}

  /**
   * Géocode un nom de lieu en France — meilleur résultat Nominatim.
   * @param nom texte à géocoder (ex. nom de salle brut, approximatif)
   * @return coordonnées du meilleur résultat, vide si aucun/erreur (log)
   */
  // Frontière d'une API externe : repli journalisé, cycle non interrompu.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public Optional<Coordonnees> geocoder(final String nom) {
    cadenceur.attendre();
    try {
      final String gabarit = BASE_URL + "?q={nom}&format=json&limit=1&countrycodes=fr";
      @SuppressWarnings("unchecked")
      final List<Map<String, Object>> resultats =
          restClient
              .get()
              .uri(gabarit, nom)
              .header("User-Agent", identite.userAgent())
              .retrieve()
              .body(TypesJson.LISTE);
      return extraireCoordonnees(resultats);
    } catch (Exception e) {
      LOG.warn("Nominatim géocodage échoué nom={} : {}", nom, e.getMessage());
      return Optional.empty();
    }
  }

  /**
   * Objet OpenStreetMap trouvé par une recherche : nom, position et étiquettes
   * ({@code wikidata}, {@code website}, {@code capacity}…).
   * @param nom nom de l'objet
   * @param position position de l'objet
   * @param etiquettes étiquettes OSM complémentaires, jamais null
   */
  public record LieuOsm(String nom, Coordonnees position, Map<String, String> etiquettes) {
    // Étiquette sans valeur ignorée : Map.copyOf refuse les valeurs nulles.
    private static Map<String, String> sansValeurNulle(final Map<String, String> etiquettes) {
      final Map<String, String> retenues = new LinkedHashMap<>();
      etiquettes.forEach(
          (cle, valeur) -> {
            if (valeur != null) {
              retenues.put(cle, valeur);
            }
          });
      return retenues;
    }

    /** Copie la table d'étiquettes : l'appelant garde la sienne. */
    public LieuOsm {
      etiquettes = etiquettes == null ? Map.of() : Map.copyOf(sansValeurNulle(etiquettes));
    }
  }

  /**
   * Résultat d'une recherche : lieux trouvés, et succès de l'appel (un échec
   * n'est pas une absence de lieu).
   * @param lieux lieux trouvés, du plus pertinent au moins pertinent
   * @param succes {@code false} si l'appel a échoué
   */
  public record ResultatRecherche(List<LieuOsm> lieux, boolean succes) {
    /** Copie la liste de lieux : l'appelant garde la sienne. */
    public ResultatRecherche {
      lieux = lieux == null ? List.of() : List.copyOf(lieux);
    }
  }

  /** Étiquette ajoutée à chaque lieu : commune de son adresse, absente si inconnue. */
  public static final String ETIQUETTE_COMMUNE = "commune";

  @SuppressWarnings("unchecked")
  private static Map<String, String> etiquettesAvecCommune(final Map<String, Object> resultat) {
    final Map<String, String> etiquettes = new LinkedHashMap<>();
    if (resultat.get("extratags") instanceof Map<?, ?> tags) {
      etiquettes.putAll((Map<String, String>) tags);
    }
    if (resultat.get("address") instanceof Map<?, ?> adresse) {
      CLES_COMMUNE.stream()
          .map(adresse::get)
          .filter(String.class::isInstance)
          .map(String.class::cast)
          .findFirst()
          .ifPresent(commune -> etiquettes.put(ETIQUETTE_COMMUNE, commune));
    }
    return etiquettes;
  }

  /**
   * Recherche des lieux par nom, avec leurs étiquettes OSM, dans un carré
   * d'environ 2 km autour d'une position quand elle est connue.
   * @param requete texte recherché (ex. « nom, ville »)
   * @param centre position autour de laquelle chercher, ou null
   * @return lieux trouvés et succès de l'appel
   */
  @SuppressWarnings({"unchecked", "PMD.AvoidCatchingGenericException"})
  public ResultatRecherche rechercherLieux(final String requete, final Coordonnees centre) {
    cadenceur.attendre();
    try {
      final StringBuilder url =
          new StringBuilder(TAILLE_URL_RECHERCHE)
              .append(BASE_URL)
              .append(
                  "?q={requete}&format=jsonv2&extratags=1&addressdetails=1&limit=5&countrycodes=fr");
      if (centre != null) {
        url.append("&bounded=1&viewbox=")
            .append(
                String.format(
                    Locale.ROOT,
                    "%.5f,%.5f,%.5f,%.5f",
                    centre.longitude() - DEMI_COTE_ZONE_DEGRES,
                    centre.latitude() + DEMI_COTE_ZONE_DEGRES,
                    centre.longitude() + DEMI_COTE_ZONE_DEGRES,
                    centre.latitude() - DEMI_COTE_ZONE_DEGRES));
      }
      final List<Map<String, Object>> resultats =
          restClient
              .get()
              .uri(url.toString(), requete)
              .header("User-Agent", identite.userAgent())
              .retrieve()
              .body(TypesJson.LISTE);
      final List<LieuOsm> lieux = new ArrayList<>();
      for (final Map<String, Object> r :
          resultats != null ? resultats : List.<Map<String, Object>>of()) {
        extraireCoordonnees(List.of(r))
            .ifPresent(
                position ->
                    lieux.add(
                        new LieuOsm((String) r.get("name"), position, etiquettesAvecCommune(r))));
      }
      return new ResultatRecherche(lieux, true);
    } catch (Exception e) {
      LOG.warn("Nominatim recherche échouée requete={} : {}", requete, e.getMessage());
      return new ResultatRecherche(List.of(), false);
    }
  }

  /**
   * Commune où tombe une position.
   * @param commune nom de la commune, vide si inconnu
   * @param codePostal code postal, vide s'il est inconnu (jamais pour Paris)
   * @param departement numéro lu dans {@code ISO3166-2-lvl6}, vide s'il est inconnu
   * @param succes {@code false} si l'appel a échoué (aucune conclusion possible)
   */
  public record ResultatCommune(
      Optional<String> commune,
      Optional<String> codePostal,
      Optional<String> departement,
      boolean succes) {

    /**
     * Résultat sans département connu.
     * @param commune nom de la commune
     * @param codePostal code postal
     * @param succes succès de l'appel
     */
    public ResultatCommune(
        final Optional<String> commune, final Optional<String> codePostal, final boolean succes) {
      this(commune, codePostal, Optional.empty(), succes);
    }
  }

  /**
   * Géocodage inverse : commune d'une position.
   * @param position coordonnées de la salle
   * @return commune et code postal trouvés, et succès de l'appel
   */
  // Frontière d'une API externe : repli journalisé, cycle non interrompu.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public ResultatCommune communeDe(final Coordonnees position) {
    Objects.requireNonNull(position, "position");
    cadenceur.attendre();
    try {
      @SuppressWarnings("unchecked")
      final Map<String, Object> reponse =
          restClient
              .get()
              .uri(
                  URL_INVERSE,
                  String.format(Locale.ROOT, "%.6f", position.latitude()),
                  String.format(Locale.ROOT, "%.6f", position.longitude()))
              .header("User-Agent", identite.userAgent())
              .retrieve()
              .body(TypesJson.TABLE);
      if (reponse == null || !(reponse.get("address") instanceof Map<?, ?> adresse)) {
        return new ResultatCommune(Optional.empty(), Optional.empty(), true);
      }
      final Optional<String> commune =
          CLES_COMMUNE.stream()
              .map(adresse::get)
              .filter(String.class::isInstance)
              .map(String.class::cast)
              .findFirst();
      final Optional<String> codePostal =
          Optional.ofNullable(adresse.get("postcode"))
              .filter(String.class::isInstance)
              .map(String.class::cast);
      final Optional<String> departement =
          Optional.ofNullable(adresse.get("ISO3166-2-lvl6"))
              .filter(String.class::isInstance)
              .map(String.class::cast)
              .map(DEPARTEMENT_ISO::matcher)
              .filter(Matcher::matches)
              .map(m -> m.group(1));
      return new ResultatCommune(commune, codePostal, departement, true);
    } catch (Exception e) {
      LOG.warn("Nominatim géocodage inverse échoué : {}", e.getMessage());
      return new ResultatCommune(Optional.empty(), Optional.empty(), false);
    }
  }

  private static Optional<Coordonnees> extraireCoordonnees(
      final List<Map<String, Object>> resultats) {
    if (resultats == null || resultats.isEmpty()) {
      return Optional.empty();
    }
    final Map<String, Object> premier = resultats.get(0);
    final Object latBrut = premier.get("lat");
    final Object lonBrut = premier.get("lon");
    if (latBrut == null || lonBrut == null) {
      return Optional.empty();
    }
    try {
      return Optional.of(
          new Coordonnees(
              Double.parseDouble(latBrut.toString()), Double.parseDouble(lonBrut.toString())));
    } catch (NumberFormatException e) {
      return Optional.empty();
    }
  }
}
