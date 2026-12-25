/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.enrichissement;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import fr.strapontin.core.BilanFetch;
import fr.strapontin.core.CompteurBilanFetch;
import fr.strapontin.core.DistanceTexte;
import fr.strapontin.core.JsonExterne;
import fr.strapontin.core.Normalisation;
import fr.strapontin.sources.SourceAvecBilanFetch;
import fr.strapontin.sources.http.ClientHttpFactory;
import fr.strapontin.sources.http.ConstantesSources;
import fr.strapontin.sources.http.TypesJson;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClient;

/**
 * Résolution des noms canoniques d'artistes via Deezer — similarité ≥
 * 0.7, résultats en cache Caffeine (TTL 7j). Salles : toujours le nom
 * inchangé (Deezer ne les référence pas).
 * @since 2.0.0
 * @author Kwaite
 */
public class ResolveurNomCanonique implements SourceAvecBilanFetch {

  private static final Logger LOG = LoggerFactory.getLogger(ResolveurNomCanonique.class);

  /**
   * Seuil de similarité : trop bas, un homonyme sans rapport mais mieux
   * référencé est retenu quand le vrai artiste n'est pas dans le pool Deezer
   * (constaté à 0.7 : Monolord/Jon Lord 0.75, The Brooks/The Kooks 0.80, Sara
   * Correia/Sara Carreira 0.846). Un vrai rapprochement (accent, casse,
   * article) vaut 1.0 après normalisation.
   */
  private static final double SEUIL_CONFIANCE_DEEZER = 0.85;

  /**
   * Fenêtre de candidats Deezer : il classe par pertinence textuelle, pas par
   * popularité ("Young Thug" renvoie "Young T.H.U.G." avant le vrai rappeur),
   * et un artiste connu peut être loin derrière des homonymes récents ("FLO"
   * huitième pour "Flo"). Large pour les comparer entre eux.
   */
  private static final int LIMITE_CANDIDATS_DEEZER = 25;

  private static final String TYPE_ARTISTE = "artiste";

  private final RestClient restClient;
  private final Cache<String, ResultatResolution> cache;
  // Bilan de panne agrégé, remonté dans logs_admin par le worker.
  private final CompteurBilanFetch compteurBilan = new CompteurBilanFetch();

  /** Source de résolution utilisée pour un nom canonique. */
  public enum SourceResolution {
    DEEZER,
    INCHANGE
  }

  /**
   * Résultat de la résolution : nom canonique et source utilisée.
   *
   * @param nom nom canonique résolu
   * @param source source ayant fourni le nom
   */
  public record ResultatResolution(String nom, SourceResolution source) {}

  /**
   * Crée une instance avec les URLs distantes, un RestClient borné (timeout
   * connexion 10s, lecture 30s — sans borne, un hoquet réseau ferait pendre
   * indéfiniment un thread worker, même classe d'incident que celle déjà
   * corrigée pour TM/Eventim) et un cache TTL 7 jours.
   */
  public ResolveurNomCanonique() {
    this(
        RestClient.builder()
            .requestFactory(
                ClientHttpFactory.creerRequestFactory(
                    Duration.ofSeconds(10), Duration.ofSeconds(30)))
            .build(),
        Caffeine.newBuilder().expireAfterWrite(7, TimeUnit.DAYS).maximumSize(10_000).build());
  }

  /**
   * Crée une instance avec un RestClient et un cache personnalisés (injection
   * de test).
   *
   * @param restClient client HTTP à utiliser
   * @param cache cache Caffeine à utiliser
   */
  public ResolveurNomCanonique(
      final RestClient restClient, final Cache<String, ResultatResolution> cache) {
    this.restClient = restClient;
    this.cache = cache;
  }

  private String rechercherDeezerArtiste(final String nom) {
    final String gabarit =
        ConstantesSources.DEEZER_BASE_URL
            + "/search/artist?q={nom}&limit="
            + LIMITE_CANDIDATS_DEEZER;
    compteurBilan.enregistrerAppel();
    final Map<String, Object> data =
        restClient.get().uri(gabarit, nom).retrieve().body(TypesJson.TABLE);
    if (data == null) {
      return null;
    }
    // Deezer annonce ses erreurs en HTTP 200.
    if (data.containsKey("error")) {
      throw new IllegalStateException("Deezer a répondu une erreur");
    }
    final List<Map<String, Object>> dataList = JsonExterne.listeOuNull(data.get("data"));
    if (dataList == null || dataList.isEmpty()) {
      return null;
    }

    final Map<String, Object> meilleurCandidat = trouverMeilleurCandidatDeezer(dataList, nom);
    if (meilleurCandidat == null) {
      return null;
    }

    final String resultat = (String) meilleurCandidat.get("name");
    if (homonymeAuxAccentsPres(resultat, nom)) {
      return null;
    }
    if (!resultat.equals(nom)) {
      LOG.info("Deezer résolution artiste='{}' → '{}'", nom, resultat);
    }
    return resultat;
  }

  // « Rose » n'est pas « ROSÉ » : un nom qui ne diffère que par les accents
  // désigne peut-être un autre artiste, sans preuve du contraire.
  private static boolean homonymeAuxAccentsPres(final String candidat, final String nom) {
    return !candidat.equalsIgnoreCase(nom)
        && Normalisation.normaliserTexte(candidat).equals(Normalisation.normaliserTexte(nom));
  }

  /**
   * Accumulateur mutable du meilleur candidat approximatif et du meilleur
   * candidat exact.
   */
  private static final class MeilleursCandidatsDeezer {
    private Map<String, Object> meilleur;
    private Map<String, Object> meilleurExact;
    private double meilleurePopularite = -1;
    private double meilleurePopulariteExacte = -1;

    private Map<String, Object> resultat() {
      return meilleurExact != null ? meilleurExact : meilleur;
    }
  }

  /**
   * Sélectionne le meilleur candidat Deezer (correspondance exacte
   * toujours prioritaire sur un homonyme mieux référencé, détail :
   * CLAUDE.md, Dédoublonnage inter-sources).
   * @param dataList résultats bruts de la recherche Deezer
   * @param nom nom recherché (non normalisé)
   * @return le candidat retenu, ou null si aucun ne dépasse le seuil
   */
  private Map<String, Object> trouverMeilleurCandidatDeezer(
      final List<Map<String, Object>> dataList, final String nom) {
    final String nomNormalise = Normalisation.normaliserTexte(nom);
    final MeilleursCandidatsDeezer acc = new MeilleursCandidatsDeezer();
    for (final Map<String, Object> candidat : dataList) {
      evaluerCandidatDeezer(acc, candidat, nomNormalise);
    }
    return acc.resultat();
  }

  /**
   * Une correspondance exacte l'emporte toujours sur un homonyme approximatif
   * plus populaire ; la popularité ne départage qu'entre candidats eux-mêmes
   * exacts.
   */
  private static void evaluerCandidatDeezer(
      final MeilleursCandidatsDeezer acc,
      final Map<String, Object> candidat,
      final String nomNormalise) {
    final String nomCandidat = (String) candidat.get("name");
    if (nomCandidat == null) {
      return;
    }
    final String nomCandidatNormalise = Normalisation.normaliserTexte(nomCandidat);
    final double similarite = DistanceTexte.similarite(nomNormalise, nomCandidatNormalise);
    if (similarite < SEUIL_CONFIANCE_DEEZER
        || !VarianteOrthographique.estVariante(nomNormalise, nomCandidatNormalise)) {
      return;
    }
    final double popularite = popularite(candidat);
    if (acc.meilleur == null || popularite > acc.meilleurePopularite) {
      acc.meilleur = candidat;
      acc.meilleurePopularite = popularite;
    }
    if (nomCandidatNormalise.equals(nomNormalise)
        && (acc.meilleurExact == null || popularite > acc.meilleurePopulariteExacte)) {
      acc.meilleurExact = candidat;
      acc.meilleurePopulariteExacte = popularite;
    }
  }

  private static double popularite(final Map<String, Object> candidat) {
    final Object nbFan = candidat.get("nb_fan");
    return nbFan instanceof Number nombre ? nombre.doubleValue() : 0;
  }

  /**
   * Retourne le bilan agrégé des appels Deezer depuis le dernier prélèvement et
   * remet les compteurs à zéro.
   *
   * @return le bilan depuis le dernier prélèvement
   */
  @Override
  public BilanFetch preleverBilan() {
    return compteurBilan.preleverBilan();
  }

  /**
   * Résout le nom canonique d'un artiste/salle — cache par clé
   * "type:nom", résolution salle toujours {@code INCHANGE}.
   * @param type "artiste" ou "salle"
   * @param nom nom brut à résoudre
   * @return résultat contenant le nom canonique et la source utilisée
   */
  // Frontière d'une API externe : repli journalisé, cycle non interrompu.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  public ResultatResolution resoudreNomCanonique(final String type, final String nom) {
    final String cleCache = type + ":" + nom;
    final ResultatResolution cached = cache.getIfPresent(cleCache);
    if (cached != null) {
      return cached;
    }

    final ResultatResolution resultat;
    if (TYPE_ARTISTE.equals(type)) {
      final String nomDeezer;
      try {
        nomDeezer = rechercherDeezerArtiste(nom);
      } catch (RuntimeException e) {
        // Une panne n'est pas mémorisée : le nom sera cherché de nouveau.
        compteurBilan.enregistrerErreur();
        LOG.warn("Deezer erreur artiste='{}' : {}", nom, e.getMessage());
        return new ResultatResolution(nom, SourceResolution.INCHANGE);
      }
      resultat =
          nomDeezer != null
              ? new ResultatResolution(nomDeezer, SourceResolution.DEEZER)
              : new ResultatResolution(nom, SourceResolution.INCHANGE);
    } else {
      resultat = new ResultatResolution(nom, SourceResolution.INCHANGE);
    }

    cache.put(cleCache, resultat);
    return resultat;
  }
}
