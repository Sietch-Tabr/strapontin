/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.spectacle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

import fr.strapontin.web.AbstractWebIntegrationTest;
import fr.strapontin.web.concert.FiltreConcerts;
import fr.strapontin.web.utilisateur.UserConfigService;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Filtre « salles suivies » des spectacles sur base réelle.
 *
 * @since 3.2.7
 * @author Kwaite
 */
class SpectacleSallesSuiviesIntegrationTest extends AbstractWebIntegrationTest {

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

  @Test
  void listerSpectacles_filtreSalles_inclutLesSousSallesDuComplexeSuivi() {
    final String utilisateur = "u-complexe";
    jdbc.update(
        "INSERT INTO users (id, username, email) VALUES (:u, :u, 'c@test.fr')",
        Map.of("u", utilisateur));
    final String complexe =
        jdbc.queryForObject(
            "INSERT INTO salles (salle_cle, nom, nom_norm) VALUES ('cx', 'Cx', 'cx') RETURNING id",
            Map.of(),
            String.class);
    final String sousSalle =
        jdbc.queryForObject(
            "INSERT INTO salles (salle_cle, nom, nom_norm, salle_parent_id)"
                + " VALUES ('ss', 'Ss', 'ss', CAST(:p AS uuid)) RETURNING id",
            Map.of("p", complexe),
            String.class);
    jdbc.update(
        "INSERT INTO user_salles (user_id, salle_id) VALUES (:u, CAST(:s AS uuid))",
        Map.of("u", utilisateur, "s", complexe));
    final String evenement =
        jdbc.queryForObject(
            "INSERT INTO evenements (artiste_norm, date, salle_norm, salle_id)"
                + " VALUES ('x', CURRENT_DATE + 30, 'ss', CAST(:s AS uuid)) RETURNING id",
            Map.of("s", sousSalle),
            String.class);
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, artiste_brut, salle_brut)"
            + " VALUES (CAST(:e AS uuid), 'ticketmaster', 'X', 'Ss')",
        Map.of("e", evenement));
    jdbc.update(
        "INSERT INTO user_matches (user_id, concert_id) VALUES (:u, CAST(:e AS uuid))",
        Map.of("u", utilisateur, "e", evenement));

    final ReponseSpectacles reponse =
        new SpectacleService(jdbc, mock(UserConfigService.class))
            .listerSpectacles(
                utilisateur,
                new FiltreConcerts(
                    null, null, null, null, null, 0, false, false, List.of("salles"), null, null));

    assertEquals(1, reponse.totalConcerts());
  }
}
