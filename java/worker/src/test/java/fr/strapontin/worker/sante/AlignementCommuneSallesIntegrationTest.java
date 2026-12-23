/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.sante;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fr.strapontin.sources.enrichissement.ClientNominatim;
import fr.strapontin.sources.ticketmaster.TicketmasterSource;
import fr.strapontin.worker.AbstractWorkerIntegrationTest;
import fr.strapontin.worker.LogsAdminWorker;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Alignement de la ville d'une salle sur la commune de sa position, sur base réelle.
 *
 * @since 3.1.2
 * @author Kwaite
 */
class AlignementCommuneSallesIntegrationTest extends AbstractWorkerIntegrationTest {

  @MockitoBean TicketmasterSource ticketmasterSource;

  @Autowired private NamedParameterJdbcTemplate jdbc;
  @Autowired private LogsAdminWorker logsAdminWorker;
  @Autowired private SignalementMatchingService signalements;

  private ClientNominatim nominatim;
  private AlignementCommuneSalles alignement;

  @BeforeEach
  void setUp() {
    jdbc.update("DELETE FROM evenements", Map.of());
    jdbc.update("DELETE FROM salles", Map.of());
    jdbc.update("DELETE FROM logs_admin", Map.of());
    nominatim = mock(ClientNominatim.class);
    alignement = new AlignementCommuneSalles(jdbc, nominatim, logsAdminWorker, signalements);
  }

  private void villeDesConcerts(final UUID salleId, final String ville) {
    jdbc.update(
        "UPDATE evenements SET ville = :ville WHERE salle_id = CAST(:id AS uuid)",
        Map.of("ville", ville, "id", salleId.toString()));
  }

  private long signalementsActifs(final UUID salleId) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM signalements_matching WHERE type = 'ville_salle_divergente'"
            + " AND resolu_le IS NULL AND entite_id = CAST(:id AS uuid)",
        Map.of("id", salleId.toString()),
        Long.class);
  }

  @Test
  void aligner_concertsNommentLaVilleActuelle_gardeLaVilleEtSignale() {
    final UUID salle = salle("Espace Malraux", "Chateaudun", null);
    villeDesConcerts(salle, "Chateaudun");
    when(nominatim.communeDe(any())).thenReturn(commune("La Chapelle-du-Noyer", "51430"));

    assertEquals(0, alignement.aligner());

    assertEquals("Chateaudun", ville(salle));
    assertEquals(1L, signalementsActifs(salle));
  }

  @Test
  void aligner_codePostalDeLaSalleConfirmeLaPosition_alignePuisFermeLeSignalement() {
    final UUID salle = salle("Le K", "Reims", null);
    jdbc.update(
        "UPDATE salles SET code_postal = '51430' WHERE id = CAST(:id AS uuid)",
        Map.of("id", salle.toString()));
    villeDesConcerts(salle, "Reims");
    when(nominatim.communeDe(any())).thenReturn(commune("Tinqueux", "51430"));

    assertEquals(1, alignement.aligner());

    assertEquals("Tinqueux", ville(salle));
    assertEquals(0L, signalementsActifs(salle));
  }

  @Test
  void aligner_codePostalDeLaSalleDifferentDeLaPosition_gardeLaVilleEtSignale() {
    final UUID salle = salle("Le K", "Reims", null);
    jdbc.update(
        "UPDATE salles SET code_postal = '51100' WHERE id = CAST(:id AS uuid)",
        Map.of("id", salle.toString()));
    villeDesConcerts(salle, "Reims");
    when(nominatim.communeDe(any())).thenReturn(commune("Tinqueux", "51430"));

    assertEquals(0, alignement.aligner());

    assertEquals("Reims", ville(salle));
    assertEquals(1L, signalementsActifs(salle));
    final String details =
        jdbc.queryForObject(
            "SELECT details::text FROM signalements_matching WHERE type = 'ville_salle_divergente'"
                + " AND entite_id = CAST(:id AS uuid)",
            Map.of("id", salle.toString()),
            String.class);
    assertTrue(details.contains("\"positionPerimeePossible\": true"), details);
    assertTrue(details.contains("51430"), details);
  }

  @Test
  void aligner_concertsNommentLaCommuneCalculee_alignePuisFermeLeSignalement() {
    final UUID salle = salle("Salle Z", "Reims", null);
    villeDesConcerts(salle, "Reims");
    when(nominatim.communeDe(any())).thenReturn(commune("Tinqueux", "51430"));
    alignement.aligner();
    assertEquals(1L, signalementsActifs(salle));

    villeDesConcerts(salle, "Tinqueux");
    jdbc.update("UPDATE salles SET commune_verifiee_le = NULL", Map.of());
    assertEquals(1, alignement.aligner());

    assertEquals("Tinqueux", ville(salle));
    assertEquals(0L, signalementsActifs(salle));
  }

  private UUID salle(final String nom, final String ville, final String wikidataId) {
    final UUID id =
        jdbc.queryForObject(
            "INSERT INTO salles (salle_cle, nom, nom_norm, dept, ville, latitude, longitude,"
                + " origine_position, wikidata_id) VALUES (:cle, :nom, :cle, '51', :ville,"
                + " 49.2397, 3.9875, 'sources', :wikidata) RETURNING id",
            new MapSqlParameterSource()
                .addValue("cle", nom.toLowerCase())
                .addValue("nom", nom)
                .addValue("ville", ville)
                .addValue("wikidata", wikidataId),
            UUID.class);
    jdbc.update(
        "INSERT INTO evenements (artiste_norm, date, salle_norm, salle_id)"
            + " VALUES ('nicolas canteloup', :date, 'x', CAST(:salle AS uuid))",
        new MapSqlParameterSource()
            .addValue("date", LocalDate.now().plusDays(10))
            .addValue("salle", id.toString()));
    return id;
  }

  private String ville(final UUID id) {
    return jdbc.queryForObject(
        "SELECT ville FROM salles WHERE id = CAST(:id AS uuid)",
        Map.of("id", id.toString()),
        String.class);
  }

  private static ClientNominatim.ResultatCommune commune(final String nom, final String cp) {
    return new ClientNominatim.ResultatCommune(Optional.of(nom), Optional.of(cp), true);
  }

  @Test
  void aligner_communeDifferenteDuMemeDepartement_corrigeLaVilleEtLaTrace() {
    final UUID leK = salle("Le K", "Reims", null);
    when(nominatim.communeDe(any())).thenReturn(commune("Tinqueux", "51430"));

    assertEquals(1, alignement.aligner());

    assertEquals("Tinqueux", ville(leK));
    assertEquals(
        1L,
        jdbc.queryForObject(
            "SELECT count(*) FROM logs_admin WHERE message LIKE '%Reims → Tinqueux%'",
            Map.of(), Long.class));
    assertNotNull(
        jdbc.queryForObject(
            "SELECT commune_verifiee_le FROM salles WHERE id = CAST(:id AS uuid)",
            Map.of("id", leK.toString()),
            OffsetDateTime.class));
  }

  @Test
  void aligner_communeIdentiqueAuxAccentsEtALaCasseSpres_neChangeRien() {
    final UUID salle = salle("Salle X", "Saint-Étienne", null);
    when(nominatim.communeDe(any())).thenReturn(commune("saint-etienne", "51100"));

    assertEquals(0, alignement.aligner());
    assertEquals("Saint-Étienne", ville(salle));
  }

  @Test
  void aligner_communeEnFormeAbregee_neSignaleRienEtGardeLaVille() {
    final UUID salle = salle("Zénith", "St Etienne", null);
    villeDesConcerts(salle, "St Etienne");
    when(nominatim.communeDe(any())).thenReturn(commune("Saint-Étienne", "51100"));

    assertEquals(0, alignement.aligner());

    assertEquals("St Etienne", ville(salle));
    assertEquals(0L, signalementsActifs(salle));
  }

  @Test
  void aligner_communeDUnAutreDepartement_neChangeRien() {
    final UUID salle = salle("Salle Y", "Reims", null);
    when(nominatim.communeDe(any())).thenReturn(commune("Charleville", "08000"));

    assertEquals(0, alignement.aligner());
    assertEquals("Reims", ville(salle));
  }

  // Opéra-Comique : un élément Wikidata sans localisation, aucune ville, aucun concert.
  @Test
  void aligner_salleSansVilleNiConcert_recoitLaCommuneDeSaPosition() {
    final UUID salle = salle("Opéra-Comique", null, "Q872222");
    jdbc.update("DELETE FROM evenements", Map.of());
    when(nominatim.communeDe(any())).thenReturn(commune("Reims", "51100"));

    assertEquals(1, alignement.aligner());

    assertEquals("Reims", ville(salle));
    assertEquals(
        1L,
        jdbc.queryForObject(
            "SELECT count(*) FROM logs_admin WHERE message LIKE '%renseignée d''après sa"
                + " position%'",
            Map.of(), Long.class));
  }

  // Paris : Nominatim ne donne aucun code postal, le département vient de ISO3166-2-lvl6.
  @Test
  void aligner_salleSansVilleEtCommuneSansCodePostal_utiliseLeDepartementIso() {
    final UUID salle = salle("Opéra-Comique", null, "Q872222");
    when(nominatim.communeDe(any()))
        .thenReturn(
            new ClientNominatim.ResultatCommune(
                Optional.of("Reims"), Optional.empty(), Optional.of("51"), true));

    assertEquals(1, alignement.aligner());
    assertEquals("Reims", ville(salle));
  }

  @Test
  void aligner_salleSansVilleEtCommuneDUnAutreDepartement_resteSansVille() {
    final UUID salle = salle("Salle W", null, null);
    when(nominatim.communeDe(any())).thenReturn(commune("Charleville", "08000"));

    assertEquals(0, alignement.aligner());
    assertNull(ville(salle));
  }

  @Test
  void aligner_salleAvecElementWikidata_neSeraPasInterrogee() {
    salle("Salle Z", "Reims", "Q123");

    assertEquals(0, alignement.aligner());
    verify(nominatim, never()).communeDe(any());
  }

  @Test
  void aligner_nominatimEnEchec_neCorrigeRienEtNeDateAucuneVerification() {
    final UUID salle = salle("Salle W", "Reims", null);
    when(nominatim.communeDe(any()))
        .thenReturn(new ClientNominatim.ResultatCommune(Optional.empty(), Optional.empty(), false));

    assertEquals(0, alignement.aligner());
    assertEquals("Reims", ville(salle));
    assertNull(
        jdbc.queryForObject(
            "SELECT commune_verifiee_le FROM salles WHERE id = CAST(:id AS uuid)",
            Map.of("id", salle.toString()),
            OffsetDateTime.class));
  }
}
