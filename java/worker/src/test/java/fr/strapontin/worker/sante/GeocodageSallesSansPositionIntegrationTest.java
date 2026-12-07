/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.sante;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fr.strapontin.sources.enrichissement.ClientNominatim;
import fr.strapontin.sources.ticketmaster.TicketmasterSource;
import fr.strapontin.worker.AbstractWorkerIntegrationTest;
import fr.strapontin.worker.LogsAdminWorker;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Géocodage des salles sans position, sur base réelle.
 *
 * @since 3.2.3
 * @author Kwaite
 */
class GeocodageSallesSansPositionIntegrationTest extends AbstractWorkerIntegrationTest {

  @MockitoBean TicketmasterSource ticketmasterSource;

  @Autowired private NamedParameterJdbcTemplate jdbc;
  @Autowired private LogsAdminWorker logsAdminWorker;

  private ClientNominatim nominatim;
  private GeocodageSallesSansPosition geocodage;

  @BeforeEach
  void setUp() {
    jdbc.update("DELETE FROM evenements", Map.of());
    jdbc.update("DELETE FROM salles", Map.of());
    nominatim = mock(ClientNominatim.class);
    geocodage = new GeocodageSallesSansPosition(jdbc, nominatim, logsAdminWorker);
  }

  private UUID salleSansPosition(final String nom, final boolean avecConcert) {
    final UUID id =
        jdbc.queryForObject(
            "INSERT INTO salles (salle_cle, nom, nom_norm, dept, ville, code_postal)"
                + " VALUES (:cle, :nom, :cle, '75', 'Paris', '75002') RETURNING id",
            Map.of("cle", nom.toLowerCase(), "nom", nom),
            UUID.class);
    if (avecConcert) {
      jdbc.update(
          "INSERT INTO evenements (artiste_norm, date, salle_norm, salle_id)"
              + " VALUES ('artiste', CURRENT_DATE + 10, 'x', CAST(:id AS uuid))",
          Map.of("id", id.toString()));
    }
    return id;
  }

  private static ClientNominatim.ResultatRecherche trouve(
      final String nom, final double latitude, final double longitude) {
    return new ClientNominatim.ResultatRecherche(
        List.of(
            new ClientNominatim.LieuOsm(
                nom, new ClientNominatim.Coordonnees(latitude, longitude), Map.of())),
        true);
  }

  private Double latitude(final UUID id) {
    return jdbc.queryForObject(
        "SELECT latitude FROM salles WHERE id = CAST(:id AS uuid)",
        Map.of("id", id.toString()),
        Double.class);
  }

  @Test
  void geocoder_positionDansLeDepartement_posePositionEtOrigine() {
    final UUID salle = salleSansPosition("Le Melo", true);
    when(nominatim.rechercherLieux(anyString(), isNull()))
        .thenReturn(trouve("Le Melo", 48.8667, 2.3447));

    assertEquals(1, geocodage.geocoder());

    assertEquals(48.8667, latitude(salle));
    assertEquals(
        "geocodage",
        jdbc.queryForObject(
            "SELECT origine_position FROM salles WHERE id = CAST(:id AS uuid)",
            Map.of("id", salle.toString()),
            String.class));
  }

  @Test
  void geocoder_positionHorsDuDepartement_laisseLaSalleSansPosition() {
    final UUID salle = salleSansPosition("Le Solo", true);
    when(nominatim.rechercherLieux(anyString(), isNull()))
        .thenReturn(trouve("Le Solo", 43.2965, 5.3698));

    assertEquals(0, geocodage.geocoder());

    assertNull(latitude(salle));
  }

  // Un autre lieu de la même ville (Laurette Théâtre pour l'Île Saint-Louis) n'est pas la salle.
  @Test
  void geocoder_lieuTrouveDeNomDifferent_laisseLaSalleSansPosition() {
    final UUID salle = salleSansPosition("Theatre de l Ile Saint-Louis Paul Rey", true);
    when(nominatim.rechercherLieux(anyString(), isNull()))
        .thenReturn(trouve("Laurette Théâtre", 48.8714, 2.3681));

    assertEquals(0, geocodage.geocoder());

    assertNull(latitude(salle));
  }

  // Un homonyme dont la commune diffère de celle de la salle ne la localise pas.
  @Test
  void geocoder_homonymeDUneAutreCommune_laisseLaSalleSansPosition() {
    final UUID salle = salleSansPosition("Le Melo", true);
    when(nominatim.rechercherLieux(anyString(), isNull()))
        .thenReturn(
            new ClientNominatim.ResultatRecherche(
                List.of(
                    new ClientNominatim.LieuOsm(
                        "Le Melo",
                        new ClientNominatim.Coordonnees(48.8667, 2.3447),
                        Map.of(ClientNominatim.ETIQUETTE_COMMUNE, "Montreuil"))),
                true));

    assertEquals(0, geocodage.geocoder());

    assertNull(latitude(salle));
  }

  // Une panne de Nominatim n'est pas une salle introuvable : l'essai n'est pas daté.
  @Test
  void geocoder_nominatimInjoignable_neDatePasLEssai() {
    final UUID salle = salleSansPosition("Ecuje", true);
    when(nominatim.rechercherLieux(anyString(), isNull()))
        .thenReturn(new ClientNominatim.ResultatRecherche(List.of(), false));

    geocodage.geocoder();

    assertNull(
        jdbc.queryForObject(
            "SELECT position_cherchee_le FROM salles WHERE id = CAST(:id AS uuid)",
            Map.of("id", salle.toString()),
            java.sql.Timestamp.class));
  }

  @Test
  void geocoder_nomOsmSansTheatreEtSansApostrophe_reconnaitLaSalle() {
    final UUID salle = salleSansPosition("Théâtre le Mélo dAmélie", true);
    when(nominatim.rechercherLieux(anyString(), isNull()))
        .thenReturn(trouve("Le Mélo d'Amélie", 48.8650, 2.3483));

    assertEquals(1, geocodage.geocoder());

    assertEquals(48.8650, latitude(salle));
  }

  @Test
  void geocoder_nomOsmEnMajusculesEtRueDeMemeNom_neRetientQueLaSalle() {
    final UUID salle = salleSansPosition("Ecuje", true);
    when(nominatim.rechercherLieux(anyString(), isNull()))
        .thenReturn(
            new ClientNominatim.ResultatRecherche(
                List.of(
                    new ClientNominatim.LieuOsm(
                        "Rue Ecuje", new ClientNominatim.Coordonnees(48.1, 2.1), Map.of()),
                    new ClientNominatim.LieuOsm(
                        "ECUJE", new ClientNominatim.Coordonnees(48.8783, 2.3529), Map.of())),
                true));

    assertEquals(1, geocodage.geocoder());

    assertEquals(48.8783, latitude(salle));
  }

  @Test
  void geocoder_salleAvecSeulementUnConcertPasse_neLInterrogePas() {
    final UUID salle = salleSansPosition("Salle ancienne", false);
    jdbc.update(
        "INSERT INTO evenements (artiste_norm, date, salle_norm, salle_id)"
            + " VALUES ('artiste', CURRENT_DATE - 10, 'x', CAST(:id AS uuid))",
        Map.of("id", salle.toString()));

    geocodage.geocoder();

    verify(nominatim, never()).rechercherLieux(anyString(), isNull());
  }

  @Test
  void geocoder_salleSansAucunConcert_neLInterrogePas() {
    salleSansPosition("Salle vide", false);

    geocodage.geocoder();

    verify(nominatim, never()).rechercherLieux(anyString(), isNull());
  }

  @Test
  void geocoder_salleDejaEssayeeRecemment_neReinterrogePas() {
    final UUID salle = salleSansPosition("Ecuje", true);
    when(nominatim.rechercherLieux(anyString(), isNull()))
        .thenReturn(new ClientNominatim.ResultatRecherche(List.of(), true));

    geocodage.geocoder();
    geocodage.geocoder();

    verify(nominatim, times(1)).rechercherLieux(anyString(), isNull());
    assertNotNull(
        jdbc.queryForObject(
            "SELECT position_cherchee_le FROM salles WHERE id = CAST(:id AS uuid)",
            Map.of("id", salle.toString()),
            java.sql.Timestamp.class));
  }
}
