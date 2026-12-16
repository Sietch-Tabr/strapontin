/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import fr.strapontin.core.Normalisation;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Recalcul des clés normalisées des ligatures et du « ı » de {@code V116} et {@code V117},
 * rejoué (idempotent) sur des fiches représentatives après migration complète.
 *
 * @since 3.2.5
 * @author Kwaite
 */
class MigrationClesLigaturesIntegrationTest extends AbstractWebIntegrationTest {

  private static final LocalDate DATE = LocalDate.of(2027, 3, 5);

  private static final String V116 = "V116__cles_normalisees_ligatures.sql";
  private static final String V117 = "V117__cles_normalisees_i_sans_point.sql";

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
    jdbc.update(
        "DELETE FROM artistes WHERE nom LIKE '%œ%' OR nom LIKE '%Coeur%' OR nom LIKE '%Atlı%'",
        Map.of());
  }

  private UUID fiche(final String cle, final String brut, final LocalDate date) {
    final UUID id =
        jdbc.queryForObject(
            "INSERT INTO evenements (artiste_norm, date, salle_norm) VALUES (:cle, :date, 'usine')"
                + " RETURNING id",
            new MapSqlParameterSource("cle", cle).addValue("date", date),
            UUID.class);
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, url, artiste_brut, salle_brut)"
            + " VALUES (:id, 'eventim', :url, :brut, 'Usine')",
        new MapSqlParameterSource("id", id)
            .addValue("url", "https://exemple.test/" + id)
            .addValue("brut", brut));
    return id;
  }

  private String cle(final UUID id) {
    return jdbc.queryForObject(
        "SELECT artiste_norm FROM evenements WHERE id = :id", Map.of("id", id), String.class);
  }

  @Test
  void migration_ficheAvecLigature_prendLaCleDeveloppee() throws IOException {
    final UUID boeuf = fiche("b uf a l usine", "Bœuf à l’Usine", DATE);
    final UUID aeden = fiche("anyma presents den", "Anyma Presents ÆDEN", DATE);
    final UUID oedipus = fiche("dipus rex", "Œdipus Rex", DATE);

    rejouerMigration(V116);

    assertEquals("boeuf a l usine", cle(boeuf));
    assertEquals("anyma presents aeden", cle(aeden));
    assertEquals("oedipus rex", cle(oedipus));
  }

  @Test
  void migration_nomAvecAutresLettresSpeciales_donneLaMemeCleQueLeCodeJava() throws IOException {
    final String brut = "Bœuf Møre Łódź";
    final String attendue = Normalisation.normaliserTexte(brut);
    final UUID fiche = fiche(attendue.replace("boeuf", "b uf"), brut, DATE);

    rejouerMigration(V116);

    assertEquals(attendue, cle(fiche));
  }

  @Test
  void migration_cleDUneAutreOrigine_resteInchangee() throws IOException {
    final UUID personnalisee = fiche("cle posee a la main", "Cœur de Pirate", DATE);
    final UUID sansLigature = fiche("coeur de pirate", "Coeur de Pirate", DATE);

    rejouerMigration(V116);

    assertEquals("cle posee a la main", cle(personnalisee));
    assertEquals("coeur de pirate", cle(sansLigature));
  }

  @Test
  void migration_collisionAvecUneFicheExistante_laisseLaCleActuelle() throws IOException {
    final UUID doublon = fiche("franc ur", "Francœur", DATE);
    final UUID existante = fiche("francoeur", "Francoeur", DATE);

    rejouerMigration(V116);

    assertEquals("franc ur", cle(doublon));
    assertEquals("francoeur", cle(existante));
  }

  @Test
  void migration_ligatureDansLeReferentielEtLesInvites_recalculeLesDeuxCles() throws IOException {
    jdbc.update(
        "INSERT INTO artistes (nom, nom_norm) VALUES ('Cœur de Pirate', 'c ur de pirate')",
        Map.of());
    final UUID id = fiche("boeuf", "Boeuf", DATE);
    jdbc.update(
        "INSERT INTO evenement_artistes (evenement_id, artiste_norm, artiste_nom)"
            + " VALUES (:id, 'j ai dit a ma s ur', 'J''ai dit à ma sœur')",
        Map.of("id", id));

    rejouerMigration(V116);

    assertEquals(
        "coeur de pirate",
        jdbc.queryForObject(
            "SELECT nom_norm FROM artistes WHERE nom = 'Cœur de Pirate'", Map.of(), String.class));
    assertEquals(
        "j ai dit a ma soeur",
        jdbc.queryForObject(
            "SELECT artiste_norm FROM evenement_artistes WHERE evenement_id = :id",
            Map.of("id", id),
            String.class));
  }

  @Test
  void migrationISansPoint_ficheEtReferentiel_prennentLaCleAvecI() throws IOException {
    final UUID fiche = fiche("mehmet atl", "Mehmet Atlı", DATE);
    jdbc.update(
        "INSERT INTO artistes (nom, nom_norm) VALUES ('Mehmet Atlı Quartet', 'mehmet atl quartet')",
        Map.of());

    rejouerMigration(V117);

    assertEquals(Normalisation.normaliserTexte("Mehmet Atlı"), cle(fiche));
    assertEquals(
        "mehmet atli quartet",
        jdbc.queryForObject(
            "SELECT nom_norm FROM artistes WHERE nom = 'Mehmet Atlı Quartet'",
            Map.of(),
            String.class));
  }

  @Test
  void migrationISansPoint_ligatureEtISansPoint_prendLaCleCompleteDuCodeJava() throws IOException {
    final String brut = "Cœur Atlı";
    final UUID fiche = fiche("c ur atl", brut, DATE);

    rejouerMigration(V117);

    assertEquals(Normalisation.normaliserTexte(brut), cle(fiche));
  }

  @Test
  void migrationISansPoint_cleDUneAutreOrigineOuCollision_resteInchangee() throws IOException {
    final UUID personnalisee = fiche("cle posee a la main", "Mehmet Atlı", DATE);
    final UUID doublon = fiche("ali atl", "Ali Atlı", DATE);
    final UUID existante = fiche("ali atli", "Ali Atli", DATE);

    rejouerMigration(V117);

    assertEquals("cle posee a la main", cle(personnalisee));
    assertEquals("ali atl", cle(doublon));
    assertEquals("ali atli", cle(existante));
  }

  private static void rejouerMigration(final String fichier) throws IOException {
    final String sql =
        new ClassPathResource("db/migration/" + fichier).getContentAsString(StandardCharsets.UTF_8);
    jdbc.getJdbcOperations().execute(sql);
  }
}
