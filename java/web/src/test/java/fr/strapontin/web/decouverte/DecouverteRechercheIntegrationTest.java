/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.decouverte;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.mock;

import fr.strapontin.web.AbstractWebIntegrationTest;
import fr.strapontin.web.concert.FiltreConcerts;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.client.RestClient;

/**
 * Recherche texte de Découverte sur base réelle : l'artiste et la salle recherchés sont ceux de la
 * meilleure observation de la fiche, le préfiltre sur toutes les observations n'y change rien.
 *
 * @since 3.2.1
 * @author Kwaite
 */
class DecouverteRechercheIntegrationTest extends AbstractWebIntegrationTest {

  private static NamedParameterJdbcTemplate jdbc;
  private DecouverteService service;

  @BeforeAll
  static void migrerBase() {
    final DriverManagerDataSource dataSource = new DriverManagerDataSource();
    dataSource.setDriverClassName("org.postgresql.Driver");
    dataSource.setUrl(postgres.getJdbcUrl());
    dataSource.setUsername(postgres.getUsername());
    dataSource.setPassword(postgres.getPassword());
    Flyway.configure().dataSource(dataSource).load().migrate();
    jdbc = new NamedParameterJdbcTemplate(dataSource);
  }

  @BeforeEach
  void creerService() {
    service = new DecouverteService(jdbc, mock(RestClient.class));
  }

  private UUID evenement(final String artisteNorm) {
    return jdbc.queryForObject(
        "INSERT INTO evenements (artiste_norm, date, salle_norm, dept)"
            + " VALUES (:artiste, :date, 'x', '75') RETURNING id",
        new MapSqlParameterSource()
            .addValue("artiste", artisteNorm)
            .addValue("date", LocalDate.now().plusDays(10)),
        UUID.class);
  }

  private void observation(
      final UUID evenement, final String source, final String artiste, final String salle) {
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, url, artiste_brut, salle_brut)"
            + " VALUES (:id, CAST(:source AS source_concert), :url, :artiste, :salle)",
        new MapSqlParameterSource()
            .addValue("id", evenement)
            .addValue("source", source)
            .addValue("url", "https://billetterie.test/" + evenement + source)
            .addValue("artiste", artiste)
            .addValue("salle", salle));
  }

  private List<String> rechercher(final String texte) {
    final FiltreConcerts filtre =
        new FiltreConcerts(
            texte, null, null, null, null, null, null, null, null, null, List.of("75"));
    return service.decouvrir("utilisateur-sans-config", filtre).concerts().stream()
        .map(ConcertDecouverte::artiste)
        .sorted()
        .toList();
  }

  @Test
  void decouvrir_rechercheSurLArtisteOuLaSalleAffiches_retrouveLesFichesCorrespondantes() {
    observation(evenement("alpha"), "ticketmaster", "Alpha Quartet", "Zenith de Paris");
    observation(evenement("beta"), "ticketmaster", "Zenith Orchestra", "Olympia");
    observation(evenement("gamma"), "ticketmaster", "Gamma", "Bercy");

    assertThat(rechercher("zenith")).containsExactly("Alpha Quartet", "Zenith Orchestra");
    assertThat(rechercher("olympia")).containsExactly("Zenith Orchestra");
    assertThat(rechercher("GAMMA")).containsExactly("Gamma");
    assertThat(rechercher("absent")).isEmpty();
  }

  // Une observation secondaire qui correspond ne suffit pas : la fiche affiche celle de la
  // billetterie prioritaire, la recherche porte sur ce qui est affiché.
  @Test
  void decouvrir_observationSecondaireSeule_neRetientPasLaFiche() {
    final UUID fiche = evenement("delta");
    observation(fiche, "ticketmaster", "Delta", "Bercy");
    observation(fiche, "eventim", "Delta", "Salle Zenith Bercy");

    assertThat(rechercher("zenith")).isEmpty();
    assertThat(rechercher("bercy")).containsExactly("Delta");
  }

  @Test
  void decouvrir_ficheDUnPassDePlusieursJours_exposeDateAConfirmer() {
    final UUID pass = evenement("epsilon");
    observation(pass, "eventim", "Epsilon", "Parc");
    jdbc.update(
        "UPDATE evenements SET date_a_confirmer = true WHERE id = :id",
        new MapSqlParameterSource("id", pass));
    observation(evenement("zeta"), "ticketmaster", "Zeta", "Parc");

    final FiltreConcerts filtre =
        new FiltreConcerts(
            null, null, null, null, null, null, null, null, null, null, List.of("75"));
    final List<ConcertDecouverte> concerts =
        service.decouvrir("utilisateur-sans-config", filtre).concerts();

    assertThat(concerts)
        .extracting(ConcertDecouverte::artiste, ConcertDecouverte::dateAConfirmer)
        .containsExactlyInAnyOrder(tuple("Epsilon", true), tuple("Zeta", false));
  }

  private void classee(final String nom, final UUID artiste, final String classification) {
    final UUID id = evenement(nom);
    observation(id, "eventim", nom, "Olympia");
    jdbc.update(
        "UPDATE evenements SET artiste_id = :artiste, classification = :classification,"
            + " genre = 'Rock' WHERE id = :id",
        new MapSqlParameterSource("id", id)
            .addValue("artiste", artiste)
            .addValue("classification", classification));
  }

  // La classification affichée est celle, majoritaire, de l'artiste : le total et les filtres la
  // calculent sans la vue et doivent donner le même résultat qu'elle.
  @Test
  void decouvrir_classificationMajoritaireDeLArtiste_totalEtFiltresSuiventLaVue() {
    final UUID artiste = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO artistes (id, nom, nom_norm) VALUES (:id, 'Eta', 'eta')",
        new MapSqlParameterSource("id", artiste));
    classee("eta un", artiste, "music");
    classee("eta deux", artiste, "music");
    classee("eta trois", artiste, "theatre");
    classee("eta quatre", artiste, null);
    classee("theta", null, "film");

    final FiltreConcerts musique =
        new FiltreConcerts(
            null, null, null, "music", null, null, null, null, null, null, List.of("75"));
    final ReponseDecouverte reponse = service.decouvrir("utilisateur-sans-config", musique);

    assertThat(reponse.concerts()).hasSize(4);
    assertThat(reponse.totalConcerts()).isEqualTo(4);
    assertThat(reponse.classificationsDisponibles())
        .contains("music", "film")
        .doesNotContain("theatre");
    assertThat(empreinte(DecouverteService.FICHES_SANS_PUBLICATION))
        .isEqualTo(empreinte("concerts"));
  }

  private String empreinte(final String fiches) {
    return jdbc.queryForObject(
        "SELECT string_agg(concat_ws('|', c.id, c.date, c.dept, c.disponible, c.genre,"
            + " c.classification), ',' ORDER BY c.id) FROM "
            + fiches
            + " c",
        new MapSqlParameterSource(),
        String.class);
  }
}
