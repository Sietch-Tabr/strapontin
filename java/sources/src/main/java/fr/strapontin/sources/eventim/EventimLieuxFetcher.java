/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.eventim;

import fr.strapontin.core.ConcertBrut;
import fr.strapontin.sources.ReponseIncompleteException;
import fr.strapontin.sources.ResultatRegion;
import fr.strapontin.sources.http.UriSources;
import java.net.URI;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Requêtes Eventim par lieu ({@code venue_names}), par villes ({@code
 * city_names}) ou par code postal, seuls filtres géographiques de l'API,
 * reprises par fenêtre de dates au-delà du plafond de l'API.
 * @since 3.0.1
 * @author Kwaite
 */
final class EventimLieuxFetcher {

  // Au-delà de 10 valeurs city_names, l'API répond 400 « Invalid search parameter ».
  private static final int VILLES_PAR_REQUETE = 10;
  private static final int MOIS_HORIZON_SALLE = 24;
  /* package-private : jours toujours couverts par un fetch par lieu (24 mois). */
  static final int JOURS_COUVERTS_SALLE = 729;
  private static final int MOIS_HORIZON_REGION = 6;
  // Eventim classe une partie des lieux parisiens sous « Paris 07 »… sans slug :
  // city_names ne les atteint pas, seul postal_code (une valeur exacte) le fait.
  private static final String DEPT_PARIS = "75";
  private static final List<String> CODES_POSTAUX_PARIS =
      Stream.concat(
              IntStream.rangeClosed(1, 20).mapToObj(n -> String.format("750%02d", n)),
              Stream.of("75116"))
          .toList();
  private static final int TOP = EventimSource.TOP_MAX;
  private static final DateTimeFormatter FORMAT_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

  private final String urlProduits;
  private final String webId;
  private final Function<URI, PageProduitsEventim> chargeur;
  private final BooleanSupplier attente;
  private final Clock horloge;
  private final ParcoursEventim parcours;

  /**
   * @param urlProduits URL de l'endpoint produits
   * @param webId identifiant du site Eventim
   * @param chargeur chargement d'une page (sans filtre de département)
   * @param attente pause avant chaque requête, {@code false} si interrompue
   */
  /* package-private : instancié par EventimSource (même package). */
  EventimLieuxFetcher(
      final String urlProduits,
      final String webId,
      final Function<URI, PageProduitsEventim> chargeur,
      final BooleanSupplier attente) {
    this(urlProduits, webId, chargeur, attente, Clock.systemDefaultZone());
  }

  /* package-private : horloge injectée par EventimSource et les tests. */
  EventimLieuxFetcher(
      final String urlProduits,
      final String webId,
      final Function<URI, PageProduitsEventim> chargeur,
      final BooleanSupplier attente,
      final Clock horloge) {
    this.urlProduits = urlProduits;
    this.webId = webId;
    this.chargeur = chargeur;
    this.attente = attente;
    this.horloge = Objects.requireNonNull(horloge, "horloge");
    this.parcours = new ParcoursEventim(chargeur, attente, horloge);
  }

  /**
   * Concerts à venir d'un lieu Eventim, toutes catégories confondues.
   * @param libelle nom exact du lieu chez Eventim
   * @return concerts trouvés
   * @throws ReponseIncompleteException si la couverture est tronquée (échec
   *     HTTP ou volume hors norme), avec les concerts reçus
   */
  /* package-private : appelé par LieuxEventim (même package). */
  List<ConcertBrut> fetchLieu(final String libelle) {
    final LocalDate fin = LocalDate.now(horloge).plusMonths(MOIS_HORIZON_SALLE);
    final ResultatRegion resultat = parcourirLieu(libelle, fin);
    exigerComplet("Eventim lieu=" + libelle, resultat.concerts(), resultat.horizon(), fin);
    return resultat.concerts();
  }

  private ResultatRegion parcourirLieu(final String libelle, final LocalDate fin) {
    return parcours.parcourirFenetres(
        debut -> requete(debut, fin).queryParam("venue_names", libelle), fin, Set.of());
  }

  // Même borne que la requête : un fetch à cheval sur minuit reste complet.
  private static void exigerComplet(
      final String requete,
      final List<ConcertBrut> recus,
      final LocalDate horizon,
      final LocalDate fin) {
    if (horizon == null || horizon.isBefore(fin.minusDays(1))) {
      throw new ReponseIncompleteException(
          requete + " : couverture tronquée au " + horizon, recus, horizon);
    }
  }

  /**
   * Repli d'un libellé non reconnu, par la liste des lieux du code postal.
   * @param codePostal code postal du lieu
   * @param identifiantSalle identifiant préfixé du lieu
   * @param libellePerime libellé déjà interrogé, jamais relu
   * @return concerts du lieu
   * @throws ReponseIncompleteException si la couverture est tronquée
   */
  /* package-private : appelé par LieuxEventim (même package). */
  List<ConcertBrut> fetchLieuParCodePostal(
      final String codePostal, final String identifiantSalle, final String libellePerime) {
    final LocalDate aujourdHui = LocalDate.now(horloge);
    final LocalDate fin = aujourdHui.plusMonths(MOIS_HORIZON_SALLE);
    final PageProduitsEventim page =
        attente.getAsBoolean()
            ? chargeur.apply(
                UriSources.encoder(
                    requete(aujourdHui, fin)
                        .queryParam("postal_code", codePostal)
                        .queryParam(ParcoursEventim.PARAM_TOP, 1)))
            : PageProduitsEventim.ECHEC;
    // Des produits sans aucun lieu : liste illisible, jamais un lieu disparu.
    if (!page.succes() || page.lieux().isEmpty() && !page.estVide()) {
      throw new ReponseIncompleteException(
          "Eventim code postal=" + codePostal + " : lieux illisibles", List.of(), null);
    }
    final List<ConcertBrut> concerts = new ArrayList<>();
    LocalDate horizon = fin.minusDays(1);
    for (final String nom : page.lieux()) {
      if (!nom.equals(libellePerime)
          && identifiantSalle.equals(MapeurProduitEventim.identifiantLieu(nom, codePostal))) {
        // Un homonyme d'un autre code postal porte le même nom : jamais rattaché au lieu.
        final ResultatRegion resultat = parcourirLieu(nom, fin);
        concerts.addAll(
            resultat.concerts().stream()
                .filter(c -> identifiantSalle.equals(c.salleSourceId()))
                .toList());
        horizon = plusProche(horizon, resultat.horizon());
      }
    }
    exigerComplet("Eventim code postal=" + codePostal, concerts, horizon, fin);
    return concerts;
  }

  /**
   * Concerts à venir des villes d'une région (Paris aussi par code postal).
   * @param villes villes à interroger (orthographe Eventim)
   * @param depts départements retenus (une ville homonyme d'un autre
   *     département est écartée)
   * @param categories catégories Eventim à inclure
   * @return concerts et dernière date couverte pour toutes les villes
   */
  /* package-private : appelé par LieuxEventim (même package). */
  ResultatRegion fetchVilles(
      final List<String> villes, final Set<String> depts, final List<String> categories) {
    final List<UnaryOperator<UriComponentsBuilder>> filtres = filtresDeZone(villes, depts);
    final LocalDate fin = LocalDate.now(horloge).plusMonths(MOIS_HORIZON_REGION);
    final List<ConcertBrut> concerts = new ArrayList<>();
    LocalDate horizon = fin.minusDays(1);
    for (final UnaryOperator<UriComponentsBuilder> filtre : filtres) {
      final ResultatRegion resultat =
          parcours.parcourirFenetres(
              debut ->
                  filtre.apply(requete(debut, fin).queryParam("categories", categories.toArray())),
              fin,
              depts);
      concerts.addAll(resultat.concerts());
      horizon = plusProche(horizon, resultat.horizon());
    }
    return new ResultatRegion(concerts, horizon);
  }

  /**
   * Lieux qui vendent ces catégories dans une région : la facette des lieux est
   * complète, une seule requête par zone suffit.
   * @param villes villes à interroger (orthographe Eventim)
   * @param depts départements (Paris aussi par code postal)
   * @param categories catégories Eventim à inclure
   * @return libellés des lieux, ceux d'une zone en échec manquant
   */
  /* package-private : appelé par DecouverteLieuxEventim (même package). */
  Set<String> listerLieux(
      final List<String> villes, final Set<String> depts, final List<String> categories) {
    final LocalDate debut = LocalDate.now(horloge);
    final LocalDate fin = debut.plusMonths(MOIS_HORIZON_REGION);
    final Set<String> lieux = new LinkedHashSet<>();
    for (final UnaryOperator<UriComponentsBuilder> filtre : filtresDeZone(villes, depts)) {
      if (!attente.getAsBoolean()) {
        break;
      }
      final UriComponentsBuilder requete =
          filtre
              .apply(requete(debut, fin).queryParam("categories", categories.toArray()))
              .replaceQueryParam(ParcoursEventim.PARAM_TOP, 1);
      lieux.addAll(chargeur.apply(UriSources.encoder(requete)).lieux());
    }
    return lieux;
  }

  private static List<UnaryOperator<UriComponentsBuilder>> filtresDeZone(
      final List<String> villes, final Set<String> depts) {
    final List<UnaryOperator<UriComponentsBuilder>> filtres = new ArrayList<>();
    for (int i = 0; i < villes.size(); i += VILLES_PAR_REQUETE) {
      final Object[] paquet =
          villes.subList(i, Math.min(i + VILLES_PAR_REQUETE, villes.size())).toArray();
      filtres.add(requete -> requete.queryParam("city_names", paquet));
    }
    if (depts.contains(DEPT_PARIS)) {
      CODES_POSTAUX_PARIS.forEach(code ->
          filtres.add(requete ->
              requete.queryParam("postal_code", code).queryParam(ParcoursEventim.PARAM_TOP, TOP)));
    }
    return filtres;
  }

  /* package-private : départements interrogés même sans ville connue. */
  static boolean interrogeableSansVille(final List<String> depts) {
    return depts.contains(DEPT_PARIS);
  }

  /**
   * Compte les concerts à venir d'un lieu (une seule page d'un résultat).
   * @param libelle nom exact du lieu chez Eventim
   * @return total annoncé par Eventim, ou -1 si la requête a échoué
   */
  /* package-private : appelé par LieuxEventim (même package). */
  int compterConcerts(final String libelle) {
    final LocalDate aujourdHui = LocalDate.now(horloge);
    final PageProduitsEventim page =
        chargeur.apply(
            UriSources.encoder(
                requete(aujourdHui, aujourdHui.plusMonths(MOIS_HORIZON_SALLE))
                    .queryParam(ParcoursEventim.PARAM_TOP, 1)
                    .queryParam("venue_names", libelle)
                    .queryParam("page", 1)));
    return page.succes() ? page.total() : -1;
  }

  private static LocalDate plusProche(final LocalDate premiere, final LocalDate seconde) {
    if (premiere == null || seconde == null) {
      return null;
    }
    return premiere.isBefore(seconde) ? premiere : seconde;
  }

  private UriComponentsBuilder requete(final LocalDate debut, final LocalDate fin) {
    return UriComponentsBuilder.fromUriString(urlProduits)
        .queryParam("webId", webId)
        .queryParam("language", "fr")
        .queryParam("date_from", FORMAT_DATE.format(debut))
        .queryParam("date_to", FORMAT_DATE.format(fin))
        .queryParam("sort", "DateAsc");
  }
}
