/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.salle;

import fr.strapontin.core.CadenceurAppels;
import fr.strapontin.core.JsonExterne;
import fr.strapontin.core.LectureBornee;
import fr.strapontin.core.Normalisation;
import fr.strapontin.core.SaisieJournal;
import fr.strapontin.sources.http.ConstantesSources;
import fr.strapontin.sources.http.TypesJson;
import fr.strapontin.web.BudgetRecherchesExternes;
import fr.strapontin.web.WorkerTriggerUtils;
import fr.strapontin.web.config.ConfigService;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

/**
 * Recherche de salles par nom via l'API Ticketmaster (recherche interactive
 * à l'ajout) — extrait de {@link SalleService} (limite 500 lignes).
 *
 * @since 2.9.1
 * @author Kwaite
 */
@Service
class SalleRechercheTicketmasterService {

  private static final Logger LOG =
      LoggerFactory.getLogger(SalleRechercheTicketmasterService.class);
  private static final String TM_VENUES_URL =
      ConstantesSources.TICKETMASTER_BASE_URL + "/venues.json";

  private final ConfigService configService;
  private final RestClient restClient;
  private final ObjectMapper objectMapper;
  private final CadenceurAppels cadenceurTicketmaster;
  private final BudgetRecherchesExternes budgetRecherches;

  /**
   * @param configService lecture de la clé API Ticketmaster
   * @param restClient client HTTP partagé
   * @param objectMapper désérialiseur JSON
   * @param cadenceurTicketmaster cadenceur partagé inter-processus avec le
   *     worker
   * @param budgetRecherches plafond global des recherches, tous utilisateurs confondus
   */
  /* package-private : instancié uniquement par SalleService (même package). */
  SalleRechercheTicketmasterService(
      final ConfigService configService,
      final RestClient restClient,
      final ObjectMapper objectMapper,
      final CadenceurAppels cadenceurTicketmaster,
      final BudgetRecherchesExternes budgetRecherches) {
    this.configService = configService;
    this.restClient = restClient;
    this.objectMapper = objectMapper;
    this.cadenceurTicketmaster = cadenceurTicketmaster;
    this.budgetRecherches = budgetRecherches;
  }

  /**
   * @param terme terme de recherche saisi par l'utilisateur
   * @return suggestions Ticketmaster, vide si aucune, si non configuré, ou en
   *     cas d'échec réseau
   */
  /* package-private : appelé par SalleService (même package). */
  // Frontière : l'échec est journalisé et l'appelant reçoit un repli.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  List<ResultatSalle> rechercher(final String terme) {
    final Optional<String> tmKey = configService.lireConfig("TICKETMASTER_API_KEY");
    if (tmKey.isEmpty()
        || !budgetRecherches.consommer(BudgetRecherchesExternes.Service.TICKETMASTER)) {
      return List.of();
    }

    try {
      final WorkerTriggerUtils.ReponseHttp reponse = appelerTicketmasterVenues(terme, tmKey.get());
      if (reponse.statut() != HttpStatus.OK.value()) {
        return List.of();
      }

      final List<Map<String, Object>> venues = extraireVenuesTM(reponse.corps());
      if (venues == null) {
        return List.of();
      }

      return venues.stream()
          .map(this::mapperVenueTM)
          .filter(r -> r.salle() != null)
          .collect(Collectors.toList());

    } catch (Exception e) {
      // Ni la trace ni le message : l'adresse appelée porte la clé API.
      LOG.warn(
          "TM recherche salle échouée pour '{}' : {}",
          SaisieJournal.neutraliser(terme, 100),
          e.getClass().getSimpleName());
      return List.of();
    }
  }

  private WorkerTriggerUtils.ReponseHttp appelerTicketmasterVenues(
      final String terme, final String tmKey) {
    final String gabarit = TM_VENUES_URL + "?keyword={terme}&countryCode=FR&size=6&apikey={cle}";

    cadenceurTicketmaster.attendre();
    return restClient
        .get()
        .uri(gabarit, terme, tmKey)
        .exchange((_, resp) ->
            new WorkerTriggerUtils.ReponseHttp(
                resp.getStatusCode().value(),
                LectureBornee.texte(resp.getBody(), LectureBornee.MAX_JSON)));
  }

  private List<Map<String, Object>> extraireVenuesTM(final String corps) {
    final Map<String, Object> root = objectMapper.readValue(corps, TypesJson.TABLE_JACKSON);
    final Map<String, Object> embedded = JsonExterne.tableOuNull(root.get("_embedded"));
    final List<Map<String, Object>> venues =
        embedded != null ? JsonExterne.listeOuNull(embedded.get("venues")) : null;
    return venues != null ? venues : List.of();
  }

  private ResultatSalle mapperVenueTM(final Map<String, Object> venue) {
    final String nomBrut = (String) venue.get("name");
    if (nomBrut == null) {
      return new ResultatSalle(null, null, null, "ticketmaster");
    }
    final String nom = Normalisation.normaliserCasse(nomBrut);
    if (nomBrut.contains("??")) {
      LOG.warn("TM salle nom corrompu id={} nom='{}'", venue.get("id"), nomBrut);
    }
    final String id = (String) venue.get("id");
    final Map<String, Object> city = JsonExterne.tableOuNull(venue.get("city"));
    final String ville = city != null ? (String) city.get("name") : null;
    final String codePostal = (String) venue.get("postalCode");
    final String dept = codePostal == null ? null : Normalisation.extraireDeptFrancais(codePostal);
    return new ResultatSalle(nom, ville, id, "ticketmaster", null, null, dept);
  }
}
