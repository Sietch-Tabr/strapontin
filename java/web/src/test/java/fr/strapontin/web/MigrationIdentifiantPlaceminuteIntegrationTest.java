/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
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
 * Renommage du lien de salle du Kilowatt par {@code V118}, rejoué (idempotent) après migration
 * complète.
 *
 * @since 3.2.6
 * @author Kwaite
 */
class MigrationIdentifiantPlaceminuteIntegrationTest extends AbstractWebIntegrationTest {

  private static final String V118 = "V118__identifiant_salle_placeminute.sql";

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
    jdbc.update("DELETE FROM salle_sources", Map.of());
    jdbc.update("DELETE FROM salles", Map.of());
  }

  private UUID lier(final String cle, final String identifiant) {
    final UUID salle =
        jdbc.queryForObject(
            "INSERT INTO salles (salle_cle, nom, nom_norm) VALUES (:cle, :cle, :cle) RETURNING id",
            Map.of("cle", cle),
            UUID.class);
    jdbc.update(
        "INSERT INTO salle_sources (salle_id, source, identifiant_externe)"
            + " VALUES (:salle, 'site_salle', :identifiant)",
        Map.of("salle", salle, "identifiant", identifiant));
    return salle;
  }

  private List<String> identifiants() {
    return jdbc.queryForList(
        "SELECT identifiant_externe FROM salle_sources ORDER BY 1", Map.of(), String.class);
  }

  @Test
  void migration_lienDuKilowatt_prendLIdentifiantPlaceminuteSansChangerDeSalle()
      throws IOException {
    final UUID kilowatt = lier("le kilowatt", "kilowatt");
    lier("triton", "triton");

    rejouerMigration();

    assertEquals(List.of("placeminute:le kilowatt", "triton"), identifiants());
    assertEquals(
        kilowatt,
        jdbc.queryForObject(
            "SELECT salle_id FROM salle_sources WHERE identifiant_externe = 'placeminute:le"
                + " kilowatt'",
            Map.of(),
            UUID.class));
  }

  @Test
  void migration_rejouee_neChangeRien() throws IOException {
    lier("le kilowatt", "kilowatt");

    rejouerMigration();
    rejouerMigration();

    assertEquals(List.of("placeminute:le kilowatt"), identifiants());
  }

  @Test
  void migration_identifiantCibleDejaPresent_laisseLAncienLien() throws IOException {
    lier("le kilowatt", "kilowatt");
    lier("le kilowatt bis", "placeminute:le kilowatt");

    rejouerMigration();

    assertEquals(List.of("kilowatt", "placeminute:le kilowatt"), identifiants());
  }

  private static void rejouerMigration() throws IOException {
    final String sql =
        new ClassPathResource("db/migration/" + V118).getContentAsString(StandardCharsets.UTF_8);
    jdbc.getJdbcOperations().execute(sql);
  }
}
