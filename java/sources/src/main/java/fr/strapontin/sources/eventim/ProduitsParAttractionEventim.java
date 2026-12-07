/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.eventim;

import fr.strapontin.core.ConcertBrut;
import fr.strapontin.sources.ReponseIncompleteException;
import fr.strapontin.sources.http.UriSources;
import java.net.URI;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Lecture des produits d'une attraction Eventim par fenêtres de dates
 * ({@code top} fait ignorer {@code page}).
 *
 * @since 3.2.4
 * @author Kwaite
 */
final class ProduitsParAttractionEventim {

  private static final int NB_FENETRES_ARTISTE = 10;
  private static final int MOIS_HORIZON = 24;

  private final String baseUrl;
  private final String webId;
  private final BooleanSupplier attente;
  private final Clock horloge;

  /**
   * @param baseUrl racine de l'API Eventim
   * @param webId identifiant du site Eventim
   * @param attente pause avant chaque fenêtre suivante, {@code false} si interrompue
   * @param horloge horloge de référence pour le premier jour et l'horizon
   */
  /* package-private : instancié par EventimSource (même package). */
  ProduitsParAttractionEventim(
      final String baseUrl,
      final String webId,
      final BooleanSupplier attente,
      final Clock horloge) {
    this.baseUrl = baseUrl;
    this.webId = webId;
    this.attente = attente;
    this.horloge = Objects.requireNonNull(horloge, "horloge");
  }

  /**
   * @param succes {@code false} si une page a échoué, ou si une fenêtre pleine ne livre
   *     plus de produit au-delà de son dernier jour (voir {@link PageProduitsEventim} ).
   * @param annonces produits annoncés par Eventim pour la première fenêtre, 0 si inconnu
   */
  /* package-private : lu par EventimSource (même package). */
  record ResultatArtisteEventim(List<ConcertBrut> concerts, boolean succes, int annonces) {
    /* package-private : appelé par fetchArtiste (même package). */
    List<ConcertBrut> concertsOuEchec(final String contexte) {
      if (!succes) {
        final int lues = new HashSet<>(concerts).size();
        throw new ReponseIncompleteException(
            contexte + " : " + lues + " séances lues sur " + annonces + " produits annoncés",
            concerts,
            null);
      }
      return concerts;
    }
  }

  /**
   * @param attractionId identifiant de l'attraction
   * @param chargeur chargement d'une page de produits
   * @return les concerts reçus et le succès de la lecture
   */
  /* package-private : appelé par EventimSource (même package). */
  ResultatArtisteEventim fetch(
      final String attractionId, final Function<URI, PageProduitsEventim> chargeur) {
    final LocalDate dateFin = LocalDate.now(horloge).plusMonths(MOIS_HORIZON);
    final List<ConcertBrut> concerts = new ArrayList<>();
    LocalDate debut = LocalDate.now(horloge);
    boolean fenetrePleine = false;
    int annonces = 0;
    for (int fenetre = 0; fenetre < NB_FENETRES_ARTISTE; fenetre++) {
      if (fenetre > 0 && !attente.getAsBoolean()) {
        return new ResultatArtisteEventim(concerts, false, annonces);
      }
      final URI uri =
          UriSources.encoder(
              UriComponentsBuilder.fromUriString(baseUrl + "/v1/products")
                  .queryParam(EventimSource.PARAM_WEB_ID, webId)
                  .queryParam(EventimSource.PARAM_LANGUE, "fr")
                  .queryParam("attraction_ids", attractionId)
                  .queryParam("date_from", debut.toString())
                  .queryParam("date_to", dateFin.toString())
                  .queryParam("sort", "DateAsc")
                  .queryParam("top", EventimSource.TOP_MAX));
      final PageProduitsEventim resultat = chargeur.apply(uri);
      if (!resultat.succes()) {
        return new ResultatArtisteEventim(concerts, false, annonces);
      }
      if (fenetre == 0) {
        annonces = resultat.total();
      }
      concerts.addAll(resultat.concerts());
      fenetrePleine = resultat.nbProduits() >= EventimSource.TOP_MAX;
      if (!fenetrePleine) {
        break;
      }
      final LocalDate derniere =
          resultat.concerts().stream()
              .map(c -> LocalDate.parse(c.date()))
              .max(LocalDate::compareTo)
              .orElse(null);
      // Une fenêtre pleine qui n'avance plus laisse des produits hors d'atteinte :
      // la lecture est incomplète, jamais présentée comme complète.
      if (derniere == null || !derniere.isAfter(debut)) {
        return new ResultatArtisteEventim(concerts, false, annonces);
      }
      // Reprise au dernier jour reçu (doublons dédoublonnés en aval).
      debut = derniere;
    }
    return new ResultatArtisteEventim(concerts, !fenetrePleine, annonces);
  }
}
