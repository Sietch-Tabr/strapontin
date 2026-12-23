package fr.strapontin.web.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;

import fr.strapontin.web.AbstractWebIntegrationTest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.ObjectMapper;

/**
 * Fusions admin sur base réelle : contraintes et reports de suivis que le SQL simulé ignore.
 *
 * @since 3.2.7
 * @author Kwaite
 */
class ReferentielFusionsIntegrationTest extends AbstractWebIntegrationTest {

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

  @BeforeEach
  void vider() {
    jdbc.update("DELETE FROM artistes", Map.of());
  }

  private static LogAdminService journal() {
    return new LogAdminService(jdbc, new ObjectMapper());
  }

  private static UUID artiste(final String nom) {
    return jdbc.queryForObject(
        "INSERT INTO artistes (nom, nom_norm) VALUES (:n, :n) RETURNING id",
        Map.of("n", nom),
        UUID.class);
  }

  private static UUID salle(final String nom) {
    return jdbc.queryForObject(
        "INSERT INTO salles (salle_cle, nom, nom_norm) VALUES (:n, :n, :n) RETURNING id",
        Map.of("n", nom),
        UUID.class);
  }

  private static void suivre(final String table, final String compte, final UUID id) {
    final String colonnes = "artiste".equals(table) ? ", artiste_affiche" : "";
    final String valeurs = "artiste".equals(table) ? ", 'x'" : "";
    jdbc.update(
        "INSERT INTO user_"
            + table
            + "s (user_id, "
            + table
            + "_id"
            + colonnes
            + ")"
            + " VALUES (:u, :id"
            + valeurs
            + ")",
        Map.of("u", compte, "id", id));
  }

  private static List<String> suiveurs(final String table, final UUID id) {
    return jdbc.queryForList(
        "SELECT user_id FROM user_" + table + "s WHERE " + table + "_id = :id ORDER BY 1",
        Map.of("id", id),
        String.class);
  }

  @Test
  void fusionnerArtistes_suivisCommunsEtPropres_toutRejointLaCibleSansDoublon() {
    compte("u1");
    compte("u2");
    final UUID cible = artiste("cible");
    final UUID source = artiste("source");
    suivre("artiste", "u1", cible);
    suivre("artiste", "u1", source);
    suivre("artiste", "u2", source);

    new ReferentielArtistesService(jdbc, journal()).fusionner(cible, source);

    assertEquals(List.of("u1", "u2"), suiveurs("artiste", cible));
    assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM artistes", Map.of(), Integer.class));
  }

  @Test
  void fusionnerSalles_suivisCommunsEtPropres_toutRejointLaCibleSansDoublon() {
    compte("u1");
    compte("u2");
    final UUID cible = salle("cible");
    final UUID source = salle("source");
    suivre("salle", "u1", cible);
    suivre("salle", "u1", source);
    suivre("salle", "u2", source);

    new ReferentielSallesService(jdbc, journal()).fusionner(cible, source);

    assertEquals(List.of("u1", "u2"), suiveurs("salle", cible));
    assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM salles", Map.of(), Integer.class));
  }
}
