/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.eventim;

import static org.assertj.core.api.Assertions.assertThat;

import fr.strapontin.core.ConcertBrut;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

class DecouverteLieuxEventimTest {

  private final List<String> requetes = new ArrayList<>();

  private DecouverteLieuxEventim decouverte(final Function<URI, PageProduitsEventim> chargeur) {
    return new DecouverteLieuxEventim(
        new EventimLieuxFetcher(
            "https://api.eventim.test/products",
            "web__eventim-fr",
            uri -> {
              requetes.add(uri.getQuery());
              return chargeur.apply(uri);
            },
            () -> true,
            HorlogeDeTest.HORLOGE));
  }

  private static PageProduitsEventim lieux(final String... noms) {
    return new PageProduitsEventim(List.of(), noms.length, 1, 1, true, List.of(noms));
  }

  private static PageProduitsEventim seance(final String dept) {
    final ConcertBrut concert =
        ConcertBrut.nouveau()
            .artiste("La Cantatrice chauve")
            .date(HorlogeDeTest.AUJOURD_HUI.plusDays(1).toString())
            .heure("19:00")
            .salle("Théâtre de la Huchette")
            .dept(dept)
            .url("https://eventim.fr/huchette")
            .source("eventim")
            .salleSourceId("eventim:internal:theatre de la huchette@75005")
            .construire();
    return new PageProduitsEventim(List.of(concert), 1, 1, 1, true, List.of());
  }

  private static boolean estUneListe(final URI uri) {
    return !uri.getQuery().contains("venue_names");
  }

  // La Huchette ne vend que du théâtre : aucun concert ne la faisait découvrir.
  @Test
  void decouvrir_lieuInconnu_estLuEnEntierEtLeLieuConnuPasRelu() {
    final DecouverteLieuxEventim decouverte =
        decouverte(uri -> estUneListe(uri) ? lieux("Accor Arena", "Huchette") : seance("93"));

    final List<ConcertBrut> concerts =
        decouverte.decouvrir(List.of("Saint Denis"), Set.of("93"), Set.of("Accor Arena"));

    assertThat(concerts).hasSize(1);
    assertThat(requetes).hasSize(2);
    assertThat(requetes.getFirst()).contains("categories=Théâtre", "categories=Humour", "top=1");
    assertThat(requetes.getLast()).contains("venue_names=Huchette").doesNotContain("categories");
    assertThat(decouverte.prelever())
        .containsExactly(
            new LieuEventim("internal:theatre de la huchette@75005", "Huchette", null, null, null));
    assertThat(decouverte.prelever()).isEmpty();
  }

  @Test
  void decouvrir_paris_listeChaqueCodePostalAvecUnSeulProduit() {
    decouverte(_ -> lieux()).decouvrir(List.of(), Set.of("75"), Set.of());

    assertThat(requetes)
        .hasSize(21)
        .allMatch(requete -> requete.contains("top=1") && !requete.contains("top=50"));
  }

  @Test
  void decouvrir_homonymeDUnAutreDepartement_nEstLuQuUneFois() {
    final DecouverteLieuxEventim decouverte =
        decouverte(uri -> estUneListe(uri) ? lieux("Le Lieu") : seance("974"));

    assertThat(decouverte.decouvrir(List.of("Saint Denis"), Set.of("93"), Set.of())).isEmpty();
    assertThat(decouverte.decouvrir(List.of("Saint Denis"), Set.of("93"), Set.of())).isEmpty();

    assertThat(requetes).hasSize(3);
    assertThat(decouverte.prelever()).isEmpty();
  }

  @Test
  void decouvrir_lieuSansSeanceLisible_estRapporteSansIdentifiant() {
    final DecouverteLieuxEventim decouverte =
        decouverte(uri -> estUneListe(uri) ? lieux("Le Lieu") : PageProduitsEventim.VIDE);

    decouverte.decouvrir(List.of("Saint Denis"), Set.of("93"), Set.of());

    assertThat(decouverte.prelever())
        .containsExactly(new LieuEventim(null, "Le Lieu", null, null, null));

    decouverte.decouvrir(List.of("Saint Denis"), Set.of("93"), Set.of());

    assertThat(requetes).hasSize(3);
    assertThat(decouverte.prelever()).isEmpty();
  }

  @Test
  void decouvrir_panneReseauAuSecondLieu_gardeLesSeancesDejaLues() {
    final DecouverteLieuxEventim decouverte =
        decouverte(uri -> {
          if (estUneListe(uri)) {
            return lieux("Huchette", "Le Lieu");
          }
          if (uri.getQuery().contains("Le Lieu")) {
            throw new ResourceAccessException("délai dépassé");
          }
          return seance("93");
        });

    assertThat(decouverte.decouvrir(List.of("Saint Denis"), Set.of("93"), Set.of())).hasSize(1);
  }
}
