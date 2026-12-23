package fr.strapontin.web.utilisateur;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

import fr.strapontin.web.AbstractWebIntegrationTest;
import fr.strapontin.web.admin.LogAdminService;
import fr.strapontin.web.artiste.ArtisteService;
import fr.strapontin.web.salle.SalleService;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

/**
 * Import en mode « écraser » : seuls les suivis du compte, et des seules rubriques fournies.
 *
 * @since 3.2.7
 * @author Kwaite
 */
class PreferencesImportIntegrationTest extends AbstractWebIntegrationTest {

  private static NamedParameterJdbcTemplate jdbc;

  @BeforeAll
  static void migrerBase() {
    final DriverManagerDataSource source = new DriverManagerDataSource();
    source.setDriverClassName("org.postgresql.Driver");
    source.setUrl(postgres.getJdbcUrl());
    source.setUsername(postgres.getUsername());
    source.setPassword(postgres.getPassword());
    Flyway.configure().dataSource(source).load().migrate();
    jdbc = new NamedParameterJdbcTemplate(source);
  }

  private static void compte(final String id) {
    jdbc.update("INSERT INTO users (id, email) VALUES (:u, :u || '@test.fr')", Map.of("u", id));
  }

  @Test
  void importer_ecraserRubriqueArtistesVide_neVideQueLesArtistesDuCompte() {
    final var artiste =
        jdbc.queryForObject(
            "INSERT INTO artistes (nom, nom_norm) VALUES ('p', 'p') RETURNING id",
            Map.of(),
            java.util.UUID.class);
    final var salle =
        jdbc.queryForObject(
            "INSERT INTO salles (salle_cle, nom, nom_norm) VALUES ('p', 'p', 'p') RETURNING id",
            Map.of(),
            java.util.UUID.class);
    for (final String id : new String[] {"imp1", "imp2"}) {
      compte(id);
      jdbc.update(
          "INSERT INTO user_artistes (user_id, artiste_id, artiste_affiche)"
              + " VALUES (:u, :a, 'p')",
          Map.of("u", id, "a", artiste));
      jdbc.update(
          "INSERT INTO user_salles (user_id, salle_id) VALUES (:u, :s)",
          Map.of("u", id, "s", salle));
    }
    final PreferencesService service =
        new PreferencesService(
            jdbc,
            new ObjectMapper(),
            mock(RestClient.class),
            mock(LogAdminService.class),
            mock(ArtisteService.class),
            mock(SalleService.class));

    service.importer("imp1", new ExportComplet(1, "x", List.of(), null, null), true, false);

    assertEquals(
        List.of("imp2"),
        jdbc.queryForList("SELECT user_id FROM user_artistes", Map.of(), String.class));
    assertEquals(
        2, jdbc.queryForObject("SELECT count(*) FROM user_salles", Map.of(), Integer.class));
  }
}
