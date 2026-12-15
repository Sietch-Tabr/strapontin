/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Retrait des fiches hors de France de {@code V117__retirer_fiches_hors_de_france.sql}, rejoué
 * (idempotent) sur des fiches représentatives après migration complète.
 *
 * @since 3.2.5
 * @author Kwaite
 */
class MigrationFichesHorsDeFranceIntegrationTest extends AbstractWebIntegrationTest {

  private static NamedParameterJdbcTemplate jdbc;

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
  void nettoyer() {
    jdbc.update("DELETE FROM evenements", Map.of());
    jdbc.update("DELETE FROM salles WHERE salle_cle LIKE 'test-%'", Map.of());
  }

  private UUID salle(final String cle, final String dept) {
    return jdbc.queryForObject(
        "INSERT INTO salles (salle_cle, nom, nom_norm, ville, dept)"
            + " VALUES (:cle, :cle, :cle, 'Ville', :dept) RETURNING id",
        Map.of("cle", cle, "dept", dept == null ? "" : dept),
        UUID.class);
  }

  private UUID fiche(final UUID salle, final String dept, final String artiste) {
    return jdbc.queryForObject(
        "INSERT INTO evenements (artiste_norm, date, salle_norm, salle_id, dept)"
            + " VALUES (:artiste, CURRENT_DATE + 30, 'x', :salle, CAST(:dept AS varchar))"
            + " RETURNING id",
        new org.springframework.jdbc.core.namedparam.MapSqlParameterSource()
            .addValue("artiste", artiste)
            .addValue("salle", salle)
            .addValue("dept", dept),
        UUID.class);
  }

  private long nombre(final UUID fiche) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM evenements WHERE id = :id", Map.of("id", fiche), Long.class);
  }

  @Test
  void migration_ficheDUneSalleSansDepartement_estRetireeEtCelleDUneSalleFrancaiseGardee()
      throws IOException {
    final UUID etrangere = fiche(salle("test-rockhal", null), null, "marguerite");
    final UUID francaise = fiche(salle("test-olympia", "75"), "75", "suzane");

    rejouerMigration();

    assertEquals(0, nombre(etrangere));
    assertEquals(1, nombre(francaise));
  }

  @Test
  void migration_salleSansDepartementSuivie_garde_sesFiches() throws IOException {
    final UUID salle = salle("test-suivie", null);
    final UUID fiche = fiche(salle, null, "pierre de maere");
    jdbc.update(
        "INSERT INTO users (id, username, email) VALUES ('u-test-etr', 'u-test-etr',"
            + " 'u-test-etr@test.fr')",
        Map.of());
    jdbc.update(
        "INSERT INTO user_salles (user_id, salle_id) VALUES ('u-test-etr', :salle)",
        Map.of("salle", salle));

    rejouerMigration();
    jdbc.update("DELETE FROM users WHERE id = 'u-test-etr'", Map.of());

    assertEquals(1, nombre(fiche));
  }

  private static void rejouerMigration() throws IOException {
    final String sql =
        new ClassPathResource("db/migration/V117__retirer_fiches_hors_de_france.sql")
            .getContentAsString(StandardCharsets.UTF_8);
    jdbc.getJdbcOperations().execute(sql);
  }
}
