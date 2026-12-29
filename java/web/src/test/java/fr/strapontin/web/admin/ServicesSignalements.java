/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import fr.strapontin.sources.enrichissement.ClientNominatim;
import fr.strapontin.web.BudgetRecherchesExternes;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import tools.jackson.databind.ObjectMapper;

/** Services de traitement des signalements montés sur une base réelle, Nominatim simulé. */
class ServicesSignalements {

  final SignalementsAdminService signalements;
  final SignalementsEtablisService etablis;
  final ElementWikidataService element;
  final FichesSignaleesService fiches;
  final LocalisationSalleService localisation;
  final ClientNominatim nominatim = mock(ClientNominatim.class);

  ServicesSignalements(final NamedParameterJdbcTemplate jdbc) {
    final ObjectMapper mapper = new ObjectMapper();
    final LogAdminService logs = new LogAdminService(jdbc, mapper);
    final DecisionsSignalement decisions = new DecisionsSignalement(jdbc, mapper, logs);
    final FermetureSignalementsCorriges fermeture = new FermetureSignalementsCorriges(jdbc);
    final BudgetRecherchesExternes budget = mock(BudgetRecherchesExternes.class);
    when(budget.consommer(any())).thenReturn(true);
    signalements =
        new SignalementsAdminService(
            jdbc,
            new SignalementsRepository(jdbc),
            new RecommandationsSignalement(jdbc, mapper),
            decisions,
            fermeture);
    etablis =
        new SignalementsEtablisService(jdbc, decisions, new ReferentielArtistesService(jdbc, logs));
    element = new ElementWikidataService(jdbc, decisions, fermeture);
    fiches =
        new FichesSignaleesService(
            jdbc, decisions, new FichesSignaleesRepository(jdbc, mapper), fermeture);
    localisation = new LocalisationSalleService(jdbc, decisions, fermeture, nominatim, budget);
  }

  static void vider(final NamedParameterJdbcTemplate jdbc) {
    jdbc.update("DELETE FROM signalements_matching", Map.of());
    jdbc.update("DELETE FROM evenements", Map.of());
    jdbc.update("DELETE FROM artiste_sources", Map.of());
    jdbc.update("DELETE FROM artistes", Map.of());
    jdbc.update(
        "UPDATE salles SET contamination_signalee = NULL, doublon_signale = NULL", Map.of());
  }
}
