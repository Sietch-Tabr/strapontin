/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.salle;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * Contrôle les identifiants de lieu reçus du client avant leur rattachement à
 * une salle partagée entre les comptes : seuls passent ceux qu'une recherche du
 * serveur a proposés, ou qu'une salle porte déjà.
 *
 * @since 3.2.8
 * @author Kwaite
 */
@Component
class ConfirmationLieu {

  private static final String TICKETMASTER = "tm:";
  private static final String OSM = "osm:";
  private static final String WIKIDATA = "wikidata:";

  private final SalleRepository salleRepository;
  private final Cache<String, Boolean> proposes =
      Caffeine.newBuilder().expireAfterWrite(Duration.ofHours(1)).maximumSize(10_000).build();

  /* package-private : instancié par Spring. */
  ConfirmationLieu(final SalleRepository salleRepository) {
    this.salleRepository = salleRepository;
  }

  /**
   * Retient les identifiants des suggestions envoyées au client.
   *
   * @param resultats suggestions d'une recherche
   */
  /* package-private : appelé par SalleController (même package). */
  void retenir(final List<ResultatSalle> resultats) {
    Objects.requireNonNull(resultats, "resultats");
    for (final ResultatSalle resultat : resultats) {
      retenir(TICKETMASTER, resultat.tmVenueId());
      retenir(OSM, resultat.osmId());
      retenir(WIKIDATA, resultat.wikidataId());
    }
  }

  private void retenir(final String source, final String identifiant) {
    if (identifiant != null) {
      proposes.put(source + identifiant, Boolean.TRUE);
    }
  }

  /**
   * @param tmVenueId identifiant de lieu Ticketmaster fourni, ou {@code null}
   * @return l'identifiant s'il est confirmé, {@code null} sinon
   */
  /* package-private : appelé par SalleController (même package). */
  String lieuTicketmaster(final String tmVenueId) {
    if (tmVenueId == null || salleRepository.trouverParIdentifiants(tmVenueId, null) != null) {
      return tmVenueId;
    }
    return propose(TICKETMASTER, tmVenueId);
  }

  /**
   * @param wikidataId identifiant Wikidata fourni, ou {@code null}
   * @return l'identifiant s'il est confirmé, {@code null} sinon
   */
  /* package-private : appelé par SalleController (même package). */
  String lieuWikidata(final String wikidataId) {
    if (wikidataId == null || salleRepository.trouverParIdentifiants(null, wikidataId) != null) {
      return wikidataId;
    }
    return propose(WIKIDATA, wikidataId);
  }

  /**
   * @param osmId identifiant OpenStreetMap fourni, ou {@code null}
   * @return l'identifiant s'il est confirmé, {@code null} sinon
   */
  /* package-private : appelé par SalleController (même package). */
  String lieuOsm(final String osmId) {
    return osmId == null ? null : propose(OSM, osmId);
  }

  private String propose(final String source, final String identifiant) {
    return proposes.getIfPresent(source + identifiant) != null ? identifiant : null;
  }
}
