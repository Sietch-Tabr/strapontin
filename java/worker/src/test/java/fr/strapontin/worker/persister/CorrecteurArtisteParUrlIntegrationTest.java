/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.persister;

import static org.junit.jupiter.api.Assertions.assertEquals;

import fr.strapontin.sources.ticketmaster.TicketmasterSource;
import fr.strapontin.worker.AbstractWorkerIntegrationTest;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Correction d'un artiste par l'url : seule une url qui ne désigne qu'une fiche
 * l'autorise, un pass ou une production en rassemble plusieurs.
 * @since 3.2.4
 * @author Kwaite
 */
class CorrecteurArtisteParUrlIntegrationTest extends AbstractWorkerIntegrationTest {

  private static final String URL = "https://www.ticketmaster.fr/event/production-1";

  @MockitoBean TicketmasterSource ticketmasterSource;

  @Autowired private NamedParameterJdbcTemplate jdbc;
  @Autowired private FusionEvenementsArtisteService fusion;

  @BeforeEach
  void vider() {
    jdbc.update("DELETE FROM user_matches", Map.of());
    jdbc.update("DELETE FROM evenements", Map.of());
  }

  private UUID fiche(final String artisteNorm, final LocalDate date, final String artisteBrut) {
    final UUID id =
        jdbc.queryForObject(
            "INSERT INTO evenements (artiste_norm, date, heure, salle_norm)"
                + " VALUES (:artiste, :date, '20:00', 'zenith') RETURNING id",
            Map.of("artiste", artisteNorm, "date", date),
            UUID.class);
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, url, artiste_brut, salle_brut)"
            + " VALUES (:id, CAST('ticketmaster' AS source_concert), :url, :brut, 'Zenith')",
        Map.of("id", id, "url", URL, "brut", artisteBrut));
    return id;
  }

  private ValeurConcert entrant(final String artiste, final String artisteNorm) {
    return FabriqueValeurConcert.nouveau()
        .artiste(artiste)
        .artisteNorm(artisteNorm)
        .date(LocalDate.now().plusMonths(2))
        .salle("Zenith")
        .salleNorm("zenith")
        .url(URL)
        .source("ticketmaster")
        .classification("divers")
        .construire();
  }

  private String artisteNorm(final UUID id) {
    return jdbc.queryForObject(
        "SELECT artiste_norm FROM evenements WHERE id = :id", Map.of("id", id), String.class);
  }

  private List<String> artistesBruts() {
    return jdbc.queryForList(
        "SELECT artiste_brut FROM observations ORDER BY artiste_brut", Map.of(), String.class);
  }

  @Test
  void corrigerParUrl_urlDeUneSeuleFiche_corrigeLArtisteEtLObservation() {
    final UUID unique =
        fiche("ancien nom corrompu", LocalDate.now().plusMonths(2), "Ancien Nom Corrompu");

    new CorrecteurArtisteParUrl(jdbc, fusion)
        .corrigerParUrl(List.of(entrant("Holiday On Ice", "holiday on ice")));

    assertEquals("holiday on ice", artisteNorm(unique));
    assertEquals(List.of("Holiday On Ice"), artistesBruts());
  }

  @Test
  void corrigerParUrl_urlPartageeParPlusieursFiches_neModifieAucuneFiche() {
    final UUID premiere = fiche("groupe a", LocalDate.now().plusMonths(2), "Groupe A");
    final UUID seconde = fiche("groupe b", LocalDate.now().plusMonths(3), "Groupe B");

    new CorrecteurArtisteParUrl(jdbc, fusion)
        .corrigerParUrl(List.of(entrant("Tout Autre Nom", "tout autre nom")));

    assertEquals("groupe a", artisteNorm(premiere));
    assertEquals("groupe b", artisteNorm(seconde));
    assertEquals(List.of("Groupe A", "Groupe B"), artistesBruts());
  }

  // Le nom corrigé existe déjà sur une autre fiche du même créneau : les deux fusionnent.
  @Test
  void corrigerParUrl_nomCorrigeDejaPresentSurLeCreneau_fusionneLesDeuxFiches() {
    final LocalDate date = LocalDate.now().plusMonths(2);
    fiche("ancien nom corrompu", date, "Ancien Nom Corrompu");
    final UUID vivante =
        jdbc.queryForObject(
            "INSERT INTO evenements (artiste_norm, date, heure, salle_norm)"
                + " VALUES ('holiday on ice', :date, '20:00', 'zenith') RETURNING id",
            Map.of("date", date),
            UUID.class);
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, url, artiste_brut, salle_brut)"
            + " VALUES (:id, CAST('eventim' AS source_concert), :url, 'Holiday On Ice', 'Zenith')",
        Map.of("id", vivante, "url", "https://www.eventim.fr/event/hoi"));

    new CorrecteurArtisteParUrl(jdbc, fusion)
        .corrigerParUrl(List.of(entrant("Holiday On Ice", "holiday on ice")));

    assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM evenements", Map.of(), Long.class));
    assertEquals(
        2L,
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM observations WHERE evenement_id = :id",
            Map.of("id", vivante),
            Long.class));
    assertEquals(List.of("Holiday On Ice", "Holiday On Ice"), artistesBruts());
  }

  // Deux billetteries : l'une ajoute au nom le titre du spectacle, ce n'est pas un nom corrompu.
  @Test
  void corrigerParUrl_ficheADeuxSourcesEtNomProlonge_gardeLeNomExistant() {
    assertNomGarde("guihome", "guihome vous detend");
    vider();
    assertNomGarde("tosca de puccini", "tosca");
  }

  // Le nom de l'artiste chez l'une, le titre du spectacle chez l'autre : les deux sont publiés.
  @Test
  void corrigerParUrl_nomPublieParUneAutreSource_gardeLeNomExistant() {
    final LocalDate date = LocalDate.now().plusMonths(2);
    final UUID id = fiche("va aimer de et avec eva rami", date, "Eva Rami");
    observationEventim(id, "Va Aimer ! De et Avec Eva Rami");

    new CorrecteurArtisteParUrl(jdbc, fusion)
        .corrigerParUrl(List.of(entrant("Eva Rami", "eva rami")));

    assertEquals("va aimer de et avec eva rami", artisteNorm(id));
    assertEquals(List.of("Eva Rami", "Va Aimer ! De et Avec Eva Rami"), artistesBruts());
  }

  // Le nom existant ne vient d'aucune billetterie : il est corrompu, deux sources ou non.
  @Test
  void corrigerParUrl_nomQuAucuneSourceNePublie_estCorrige() {
    final UUID id = fiche("nino arbol", LocalDate.now().plusMonths(2), "Niño Árbol");
    observationEventim(id, "Nino Arial");

    new CorrecteurArtisteParUrl(jdbc, fusion)
        .corrigerParUrl(List.of(entrant("Nino Arial", "nino arial")));

    assertEquals("nino arial", artisteNorm(id));
  }

  private void observationEventim(final UUID id, final String brut) {
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, url, artiste_brut, salle_brut)"
            + " VALUES (:id, CAST('eventim' AS source_concert), 'https://www.eventim.fr/e/1',"
            + " :brut, 'Zenith')",
        Map.of("id", id, "brut", brut));
  }

  private void assertNomGarde(final String existant, final String recu) {
    final UUID id = fiche(existant, LocalDate.now().plusMonths(2), existant);
    observationEventim(id, existant);

    new CorrecteurArtisteParUrl(jdbc, fusion).corrigerParUrl(List.of(entrant(recu, recu)));

    assertEquals(existant, artisteNorm(id));
    assertEquals(List.of(existant, existant), artistesBruts());
  }
}
