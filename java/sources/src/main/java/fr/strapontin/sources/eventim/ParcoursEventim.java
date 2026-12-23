/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.eventim;

import fr.strapontin.core.ConcertBrut;
import fr.strapontin.sources.ResultatRegion;
import fr.strapontin.sources.http.UriSources;
import java.net.URI;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Lecture d'une requête produits par pages et par fenêtres de dates
 * successives, au-delà des plafonds de l'API.
 * @since 3.2.7
 * @author Kwaite
 */
final class ParcoursEventim {

  /* package-private : posé sur la requête, il remplace la pagination. */
  static final String PARAM_TOP = "top";
  private static final int NB_FENETRES_MAX = 20;
  private static final int TOP = EventimSource.TOP_MAX;

  private final Function<URI, PageProduitsEventim> chargeur;
  private final BooleanSupplier attente;
  private final Clock horloge;

  /* package-private : instancié par EventimLieuxFetcher. */
  ParcoursEventim(
      final Function<URI, PageProduitsEventim> chargeur,
      final BooleanSupplier attente,
      final Clock horloge) {
    this.chargeur = Objects.requireNonNull(chargeur, "chargeur");
    this.attente = Objects.requireNonNull(attente, "attente");
    this.horloge = Objects.requireNonNull(horloge, "horloge");
  }

  /**
   * Parcourt une requête par fenêtres de dates successives jusqu'à épuisement.
   * @return concerts, et dernière date couverte (null si aucune garantie)
   */
  /* package-private : appelé par EventimLieuxFetcher. */
  ResultatRegion parcourirFenetres(
      final Function<LocalDate, UriComponentsBuilder> requeteDepuis,
      final LocalDate fin,
      final Set<String> depts) {
    final List<ConcertBrut> concerts = new ArrayList<>();
    LocalDate debut = LocalDate.now(horloge);
    for (int fenetre = 0; fenetre < NB_FENETRES_MAX; fenetre++) {
      if (!attente.getAsBoolean()) {
        return new ResultatRegion(concerts, null);
      }
      final Parcours parcours = parcourirPages(requeteDepuis.apply(debut));
      concerts.addAll(
          parcours.concerts().stream()
              .filter(c -> depts.isEmpty() || depts.contains(c.dept()))
              .toList());
      if (!parcours.succes()) {
        return new ResultatRegion(concerts, null);
      }
      if (!parcours.plafonne()) {
        return new ResultatRegion(concerts, fin.minusDays(1));
      }
      // Reprise au dernier jour reçu, partiellement couvert ; les doublons sont
      // dédoublonnés en aval.
      final LocalDate derniere = parcours.derniereDate();
      if (derniere == null || !derniere.isAfter(debut)) {
        return new ResultatRegion(concerts, derniere != null ? derniere.minusDays(1) : null);
      }
      debut = derniere;
    }
    return new ResultatRegion(concerts, debut.minusDays(1));
  }

  private record Parcours(
      List<ConcertBrut> concerts, boolean succes, boolean plafonne, LocalDate derniereDate) {}

  // Avec top, page est ignoré : une seule requête, plafonnée si elle revient pleine.
  private Parcours parcourirPages(final UriComponentsBuilder requete) {
    if (requete.build().getQueryParams().containsKey(PARAM_TOP)) {
      final PageProduitsEventim resultat = chargeur.apply(UriSources.encoder(requete));
      return resultat.succes()
          ? new Parcours(
              resultat.concerts(),
              true,
              resultat.nbProduits() >= TOP,
              derniereDate(resultat.concerts()))
          : new Parcours(List.of(), false, false, null);
    }
    final List<ConcertBrut> concerts = new ArrayList<>();
    int totalPages = 0;
    for (int page = 1; page <= EventimSource.PLAFOND_PAGES; page++) {
      if (page > 1 && !attente.getAsBoolean()) {
        return new Parcours(concerts, false, false, null);
      }
      final PageProduitsEventim resultat =
          chargeur.apply(UriSources.encoder(requete.cloneBuilder().queryParam("page", page)));
      if (!resultat.succes()) {
        return new Parcours(concerts, false, false, null);
      }
      concerts.addAll(resultat.concerts());
      totalPages = resultat.totalPages();
      if (resultat.estVide() || page >= totalPages) {
        break;
      }
    }
    return new Parcours(
        concerts, true, totalPages >= EventimSource.PLAFOND_PAGES, derniereDate(concerts));
  }

  private static LocalDate derniereDate(final List<ConcertBrut> concerts) {
    return concerts.stream()
        .map(concert -> LocalDate.parse(concert.date()))
        .max(LocalDate::compareTo)
        .orElse(null);
  }
}
