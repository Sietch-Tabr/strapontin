/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import fr.strapontin.sources.enrichissement.ClientNominatim;
import fr.strapontin.web.AbstractWebIntegrationTest;
import fr.strapontin.web.ErreurMetier;
import fr.strapontin.web.admin.RequeteDecisionFiches.Decision;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Corrections faites depuis un signalement, sur PostgreSQL réel : déclencheurs, vue {@code
 * concerts} et retour en arrière ne se vérifient pas avec un jdbc simulé.
 *
 * @since 3.2.9
 * @author Kwaite
 */
class TraitementSignalementsIntegrationTest extends AbstractWebIntegrationTest {

  private static NamedParameterJdbcTemplate jdbc;

  private ServicesSignalements services;
  private UUID salle;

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
  void setUp() {
    ServicesSignalements.vider(jdbc);
    services = new ServicesSignalements(jdbc);
    salle =
        jdbc.queryForObject(
            "INSERT INTO salles (salle_cle, nom, nom_norm, dept) VALUES (:cle, 'Le Lieu',"
                + " 'le lieu', '75') RETURNING id",
            Map.of("cle", "lieu-" + UUID.randomUUID()),
            UUID.class);
  }

  private UUID creerFiche(final String artiste, final int absences) {
    final UUID id =
        jdbc.queryForObject(
            "INSERT INTO evenements (artiste_norm, salle_norm, salle_id, date, heure,"
                + " absences_consecutives) VALUES (:artiste, 'le lieu', :salle, CURRENT_DATE + 4,"
                + " '20:00', :absences) RETURNING id",
            Map.of("artiste", artiste, "salle", salle, "absences", absences),
            UUID.class);
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, url, artiste_brut, salle_brut)"
            + " VALUES (:id, 'eventim', :url, :artiste, 'Le Lieu')",
        Map.of("id", id, "url", "https://exemple.test/" + id, "artiste", artiste));
    return id;
  }

  private long signaler(final String type, final String entite, final UUID id, final String json) {
    return jdbc.queryForObject(
        "INSERT INTO signalements_matching (type, entite_type, entite_id, confiance, details)"
            + " VALUES (:type, :entite, :id, 'haute', CAST(:details AS jsonb)) RETURNING id",
        Map.of("type", type, "entite", entite, "id", id, "details", json),
        Long.class);
  }

  private long signalerPaire(final UUID fiche, final UUID jumeau) {
    return signaler(
        "creneau_double_meme_source", "evenement", fiche, "{\"jumeau\": \"" + jumeau + "\"}");
  }

  private ReponseSignalements aTraiter() {
    return services.signalements.lister(VueSignalements.A_TRAITER, 0);
  }

  private long visibles() {
    return jdbc.queryForObject("SELECT count(*) FROM concerts", Map.of(), Long.class);
  }

  @Test
  void lister_paireDontUneFicheNestPlusRenvoyee_recommandeDeLEcarter() {
    final UUID gardee = creerFiche("nada surf", 0);
    final UUID perdue = creerFiche("nada surf live", 6);
    final long id = signalerPaire(gardee, perdue);

    final EntreeSignalement.Recommandation conseil =
        aTraiter().signalements().getFirst().recommandation();

    assertEquals(Decision.ECARTER.name(), conseil.action());
    assertEquals(List.of(perdue.toString()), conseil.valeurs());
    final List<FicheSignalee> fiches = services.fiches.lister(id).orElseThrow();
    assertEquals(2, fiches.size());
    assertEquals(1, fiches.getFirst().liens().size());
    assertEquals(1, fiches.stream().filter(FicheSignalee::nonRenvoyee).count());
  }

  @Test
  void decider_ecarterUneFiche_laMasqueDurablementPuisLAnnulationLaRetablit() {
    final UUID gardee = creerFiche("nada surf", 0);
    final UUID enTrop = creerFiche("nada surf live", 0);
    final long id = signalerPaire(gardee, enTrop);

    assertTrue(
        services.fiches.decider(id, new RequeteDecisionFiches(Decision.ECARTER, List.of(enTrop))));

    assertEquals(1, visibles());
    assertEquals(0, aTraiter().total());
    // La billetterie qui la publie encore la remet en vente : la décision tient.
    jdbc.update("UPDATE evenements SET statut = 'onsale' WHERE id = :id", Map.of("id", enTrop));
    assertEquals(1, visibles());

    assertTrue(services.signalements.annulerDecision(id));
    assertEquals(2, visibles());
    assertEquals(1, aTraiter().total());
  }

  @Test
  void decider_annulerUneFiche_laMontreAnnuleeMemeRepubliee() {
    final UUID fiche = creerFiche("jain", 6);
    final long id = signaler("fiche_suivie_en_absence", "evenement", fiche, "{}");

    services.fiches.decider(id, new RequeteDecisionFiches(Decision.ANNULER, List.of(fiche)));
    jdbc.update("UPDATE evenements SET statut = 'onsale' WHERE id = :id", Map.of("id", fiche));

    assertEquals(
        "cancelled",
        jdbc.queryForObject(
            "SELECT statut FROM concerts WHERE id = :id", Map.of("id", fiche), String.class));
  }

  @Test
  void decider_ficheEtrangereAuSignalement_estRefusee() {
    final UUID fiche = creerFiche("jain", 6);
    final UUID autre = creerFiche("zaz", 0);
    final long id = signaler("fiche_suivie_en_absence", "evenement", fiche, "{}");

    assertFalse(
        services.fiches.decider(id, new RequeteDecisionFiches(Decision.ECARTER, List.of(autre))));
    assertEquals(2, visibles());
  }

  @Test
  void decider_unePartieDesFichesDUneSalle_laisseLeResteATraiter() {
    final List<UUID> absentes =
        List.of(creerFiche("a", 6), creerFiche("b", 6), creerFiche("c", 6), creerFiche("d", 6));
    creerFiche("vue", 0);
    final long id = signaler("salle_fiches_en_absence", "salle", salle, "{}");
    assertEquals(
        Decision.ANNULER.name(), aTraiter().signalements().getFirst().recommandation().action());

    services.fiches.decider(
        id, new RequeteDecisionFiches(Decision.MAINTENIR, List.of(absentes.getFirst())));

    assertEquals(1, aTraiter().total());
    assertEquals(1, aTraiter().totaux().traites());
    assertEquals(3, services.fiches.lister(id).orElseThrow().size());
  }

  @Test
  void declarerPlusieursScenes_refermeTousLesCreneauxDoublesDeLaSalle() {
    final long premier = signalerPaire(creerFiche("a", 0), creerFiche("b", 0));
    signalerPaire(creerFiche("c", 0), creerFiche("d", 0));
    assertEquals(
        ActionsSignalement.PLUSIEURS_SCENES,
        aTraiter().signalements().getFirst().recommandation().action());

    assertTrue(services.fiches.declarerPlusieursScenes(premier));

    assertEquals(0, aTraiter().total());
  }

  @Test
  void lister_ficheCorrigeeAilleurs_refermeLeSignalementSansAttendreLaNuit() {
    final UUID fiche = creerFiche("a", 0);
    final UUID jumeau = creerFiche("b", 0);
    signalerPaire(fiche, jumeau);
    jdbc.update("DELETE FROM evenements WHERE id = :id", Map.of("id", jumeau));

    assertEquals(0, aTraiter().total());
    assertEquals(0, aTraiter().totaux().traites(), "aucune décision n'a été prise");
  }

  @Test
  void localisation_positionRetenue_resisteALaCollecteEtSAnnule() {
    final long id = signaler("salle_sans_position", "salle", salle, "{}");
    final ClientNominatim.Coordonnees paris = new ClientNominatim.Coordonnees(48.86, 2.35);
    when(services.nominatim.rechercherLieux(any(), any()))
        .thenReturn(
            new ClientNominatim.ResultatRecherche(
                List.of(
                    new ClientNominatim.LieuOsm("Le Lieu", paris, Map.of()),
                    new ClientNominatim.LieuOsm(
                        "Le Lieu de Lyon", new ClientNominatim.Coordonnees(45.75, 4.85), Map.of())),
                true));
    when(services.nominatim.communeDe(any()))
        .thenReturn(
            new ClientNominatim.ResultatCommune(
                Optional.of("Paris"), Optional.of("75001"), Optional.of("75"), true));

    final PropositionLocalisation proposition = services.localisation.proposer(id).orElseThrow();
    assertEquals(1, proposition.propositions().size(), "Lyon est hors du département");
    assertEquals("Paris", proposition.propositions().getFirst().ville());

    assertTrue(
        services.localisation.enregistrer(id, new RequeteLocalisation(48.86, 2.35, "Paris", "")));
    jdbc.update(
        "UPDATE salles SET latitude = 1, longitude = 1, ville = 'Autre',"
            + " origine_position = 'sources' WHERE id = :id",
        Map.of("id", salle));
    final Map<String, Object> apres = lireSalle();
    assertEquals(48.86, (Double) apres.get("latitude"), 1e-9);
    assertEquals("Paris", apres.get("ville"));
    assertEquals("administrateur", apres.get("origine_position"));

    assertTrue(services.signalements.annulerDecision(id));
    assertNull(lireSalle().get("latitude"));
    assertNull(lireSalle().get("ville"));
  }

  @Test
  void annulerDecision_neRendQueCeQueLaDecisionAvaitChange() {
    final UUID fiche = creerFiche("jain", 0);
    jdbc.update("UPDATE evenements SET ville = 'Lyon', dept = '69'", Map.of());
    final long position = signaler("salle_sans_position", "salle", salle, "{}");
    final long ville = signaler("incoherence_dept_salle", "salle", salle, "{}");
    services.localisation.enregistrer(position, new RequeteLocalisation(48.86, 2.35, null, null));
    services.localisation.enregistrer(ville, new RequeteLocalisation(null, null, "Paris", null));

    // La billetterie republie sa commune : celle de l'administrateur reste.
    jdbc.update("UPDATE evenements SET ville = 'Lyon' WHERE id = :id", Map.of("id", fiche));
    assertEquals("Paris", villeAffichee());

    assertTrue(services.signalements.annulerDecision(position));
    assertNull(lireSalle().get("latitude"));
    assertEquals("Paris", lireSalle().get("ville"));

    assertTrue(services.signalements.annulerDecision(ville));
    assertEquals("Lyon", villeAffichee());
  }

  private String villeAffichee() {
    return jdbc.queryForObject("SELECT ville FROM concerts", Map.of(), String.class);
  }

  @Test
  void annulerDecision_memeValeurDecideeDepuis_estRefusee() {
    final long premiere = signaler("salle_sans_position", "salle", salle, "{}");
    final long seconde = signaler("incoherence_dept_salle", "salle", salle, "{}");
    services.localisation.enregistrer(premiere, new RequeteLocalisation(48.86, 2.35, null, null));
    services.localisation.enregistrer(seconde, new RequeteLocalisation(48.87, 2.36, null, null));

    assertThrows(ErreurMetier.class, () -> services.signalements.annulerDecision(premiere));

    assertTrue(services.signalements.annulerDecision(seconde));
    assertEquals(48.86, (Double) lireSalle().get("latitude"), 1e-9);
  }

  @Test
  void annulerDecision_ficheDisparue_estRefusee() {
    final UUID fiche = creerFiche("jain", 6);
    final long id = signaler("fiche_suivie_en_absence", "evenement", fiche, "{}");
    services.fiches.decider(id, new RequeteDecisionFiches(Decision.ANNULER, List.of(fiche)));
    jdbc.update("DELETE FROM evenements WHERE id = :id", Map.of("id", fiche));

    assertThrows(ErreurMetier.class, () -> services.signalements.annulerDecision(id));
  }

  @Test
  void decider_maintenirUneSeanceAnnoncee_annuleeParUneBilletterie_laRemetEnVente() {
    final UUID fiche = creerFiche("jain", 0);
    jdbc.update(
        "UPDATE evenements SET statut = 'cancelled', annule_le = now() - interval '1 hour'",
        Map.of());
    final long id = signaler("annulation_une_billetterie", "evenement", fiche, "{}");

    services.fiches.decider(id, new RequeteDecisionFiches(Decision.MAINTENIR, List.of(fiche)));

    assertEquals(
        "onsale", jdbc.queryForObject("SELECT statut FROM concerts", Map.of(), String.class));
  }

  @Test
  void localisation_positionHorsDuDepartement_estRefusee() {
    final long id = signaler("salle_sans_position", "salle", salle, "{}");
    final RequeteLocalisation lyon = new RequeteLocalisation(45.75, 4.85, null, null);

    assertThrows(ErreurMetier.class, () -> services.localisation.enregistrer(id, lyon));
  }

  @Test
  void ecarterElement_neRevientPlusSurLaSalle() {
    jdbc.update(
        "UPDATE salles SET wikidata_id = 'Q1', nom_affiche = 'Autre lieu', latitude = 1,"
            + " longitude = 1, origine_position = 'wikidata' WHERE id = :id",
        Map.of("id", salle));
    final long id = signaler("position_wikidata_incoherente", "salle", salle, "{}");

    assertTrue(services.element.ecarter(id));
    jdbc.update(
        "UPDATE salles SET wikidata_id = 'Q1', nom_affiche = 'Autre lieu' WHERE id = :id",
        Map.of("id", salle));

    assertNull(lireSalle().get("wikidata_id"));
    assertNull(lireSalle().get("nom_affiche"));
    assertNull(lireSalle().get("latitude"));

    assertTrue(services.signalements.annulerDecision(id));
    assertEquals("Q1", lireSalle().get("wikidata_id"));
  }

  @Test
  void confirmerElement_elementEcarteParLeControle_estAttribue() {
    final long id =
        signaler("wikidata_coordonnees_divergentes", "salle", salle, "{\"wikidataId\": \"Q7\"}");

    assertTrue(services.element.confirmer(id));

    assertEquals("Q7", lireSalle().get("wikidata_id"));
    assertFalse(services.element.confirmer(id), "déjà traité");
  }

  private Map<String, Object> lireSalle() {
    return jdbc.queryForMap("SELECT * FROM salles WHERE id = :id", Map.of("id", salle));
  }
}
