/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.persister;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import fr.strapontin.core.FusionSallesSql;
import fr.strapontin.sources.ticketmaster.TicketmasterSource;
import fr.strapontin.worker.AbstractWorkerIntegrationTest;
import fr.strapontin.worker.maintenance.WorkerPurgeService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Une décision de l'administrateur survit aux fusions de la nuit (PostgreSQL réel).
 *
 * @since 3.2.9
 * @author Kwaite
 */
class DecisionsAdministrateurIntegrationTest extends AbstractWorkerIntegrationTest {

  @MockitoBean TicketmasterSource ticketmasterSource;

  @Autowired private FusionEvenementsArtisteService fusion;
  @Autowired private WorkerPurgeService purge;
  @Autowired private NamedParameterJdbcTemplate jdbc;

  @BeforeEach
  void nettoyerBase() {
    jdbc.update("DELETE FROM evenements", Map.of());
    jdbc.update("DELETE FROM salles", Map.of());
  }

  private UUID creerSalle(final String cle) {
    return jdbc.queryForObject(
        "INSERT INTO salles (salle_cle, nom, nom_norm, dept, ville) VALUES (:cle, :cle, :cle, '75',"
            + " 'Paris') RETURNING id",
        Map.of("cle", cle),
        UUID.class);
  }

  // Deux graphies que la fusion nocturne réunit.
  private void creerPaire(final String decision) {
    final UUID salle = creerSalle("zenith test");
    for (final String artiste : List.of("elias j tv band", "elias jtv band")) {
      jdbc.update(
          "WITH e AS (INSERT INTO evenements (artiste_norm, date, heure, salle_norm, salle_id)"
              + " VALUES (:artiste, CURRENT_DATE + 60, '20:30', 'zenith test', :salle)"
              + " RETURNING id) INSERT INTO observations (evenement_id, source, artiste_brut,"
              + " salle_brut) SELECT id, 'ticketmaster', :artiste, 'Zenith Test' FROM e",
          Map.of("artiste", artiste, "salle", salle));
    }
    jdbc.update(
        "UPDATE evenements SET decision_admin = :decision, decision_admin_le = now(),"
            + " statut = 'cancelled' WHERE artiste_norm = 'elias j tv band'",
        Map.of("decision", decision));
  }

  private List<Map<String, Object>> visibles() {
    return jdbc.queryForList("SELECT id, statut FROM concerts", Map.of());
  }

  @Test
  void fusion_ficheEcarteeEtFicheEnVente_laSeanceResteVisible() {
    creerPaire("ecartee");

    assertEquals(1, fusion.fusionner());

    assertEquals(1, visibles().size());
  }

  @Test
  void fusion_seanceAnnuleeParLAdministrateur_resteAnnulee() {
    creerPaire("annulee");

    assertEquals(1, fusion.fusionner());

    assertEquals("cancelled", visibles().getFirst().get("statut"));
  }

  @Test
  void fusionDeSalles_positionDecidee_lEmporteSurUnePositionCalculee() {
    final UUID gardee = creerSalle("gardee");
    final UUID absorbee = creerSalle("absorbee");
    jdbc.update(
        "UPDATE salles SET latitude = 1, longitude = 1, origine_position = 'geocodage'"
            + " WHERE id = :id",
        Map.of("id", gardee));
    jdbc.update(
        "UPDATE salles SET latitude = 48.86, longitude = 2.35, origine_position ="
            + " 'administrateur', position_admin_le = now(), ville = 'Pantin',"
            + " ville_admin_le = now(), wikidata_ecartes = '{Q1}' WHERE id = :id",
        Map.of("id", absorbee));

    FusionSallesSql.reporterMetadonnees(
        jdbc, Map.of("cible", gardee.toString(), "source", absorbee.toString()));

    final Map<String, Object> apres =
        jdbc.queryForMap(
            "SELECT latitude, ville, wikidata_ecartes::text AS ecartes FROM salles WHERE id = :id",
            Map.of("id", gardee));
    assertEquals(48.86, (Double) apres.get("latitude"), 1e-9);
    assertEquals("Pantin", apres.get("ville"));
    assertEquals("{Q1}", apres.get("ecartes"));
  }

  @Test
  void fusionDeSalles_elementEcarteDeLaSalleConservee_gardeLeResteDesMetadonnees() {
    final UUID gardee = creerSalle("gardee");
    final UUID absorbee = creerSalle("absorbee");
    jdbc.update("UPDATE salles SET wikidata_ecartes = '{Q1}' WHERE id = :id", Map.of("id", gardee));
    jdbc.update(
        "UPDATE salles SET wikidata_id = 'Q1', plusieurs_scenes = true WHERE id = :id",
        Map.of("id", absorbee));

    FusionSallesSql.reporterMetadonnees(
        jdbc, Map.of("cible", gardee.toString(), "source", absorbee.toString()));

    final Map<String, Object> apres =
        jdbc.queryForMap(
            "SELECT wikidata_id, plusieurs_scenes FROM salles WHERE id = :id",
            Map.of("id", gardee));
    assertNull(apres.get("wikidata_id"));
    assertEquals(true, apres.get("plusieurs_scenes"));
  }

  // Sans sa salle, la fiche écartée ne serait plus reconnue : la collecte la recréerait visible.
  @Test
  void purgerSalles_salleDUneFicheEcartee_estGardee() {
    creerPaire("ecartee");
    jdbc.update("DELETE FROM evenements WHERE decision_admin IS NULL", Map.of());

    purge.executerPurgerSalles();

    assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM salles", Map.of(), Integer.class));
  }
}
