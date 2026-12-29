/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.sante;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.strapontin.sources.ticketmaster.TicketmasterSource;
import fr.strapontin.worker.AbstractWorkerIntegrationTest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Invariants objectifs des données ({@link ControleInvariantsDonnees}) sur base réelle.
 *
 * @since 3.0.2
 * @author Kwaite
 */
class ControleInvariantsDonneesIntegrationTest extends AbstractWorkerIntegrationTest {

  @MockitoBean TicketmasterSource ticketmasterSource;

  @Autowired private NamedParameterJdbcTemplate jdbc;
  @Autowired private SignalementMatchingService signalements;

  private ControleInvariantsDonnees controle;

  @BeforeEach
  void setUp() {
    // Le nettoyage commun ne vide pas les sessions : un échec laisserait des sessions aux tests
    // suivants.
    jdbc.update("DELETE FROM spring_session", Map.of());
    controle = new ControleInvariantsDonnees(jdbc, signalements);
  }

  private UUID creerSalle() {
    return jdbc.queryForObject(
        "INSERT INTO salles (salle_cle, nom, nom_norm, ville, dept) VALUES ('l embarcadere',"
            + " 'L''Embarcadère', 'l embarcadere', 'Paris', '75') RETURNING id",
        Map.of(),
        UUID.class);
  }

  private void evenement(final UUID salle, final String artiste, final String dept) {
    jdbc.update(
        "INSERT INTO evenements (artiste_norm, date, heure, salle_norm, salle_id, dept)"
            + " VALUES (:artiste, CURRENT_DATE + 30, '20:00', 'l embarcadere',"
            + " CAST(:salle AS uuid), :dept)",
        Map.of("artiste", artiste, "salle", salle.toString(), "dept", dept));
  }

  private List<String> actifs() {
    return jdbc.queryForList(
        "SELECT type FROM signalements_matching WHERE resolu_le IS NULL ORDER BY type",
        Map.of(),
        String.class);
  }

  // L'Embarcadère : une seule source, concerts d'Aubervilliers (93) et de Boulogne-sur-Mer (62).
  @Test
  void verifier_salleSurDeuxDepartements_signaleEtRefermeUneFoisCorrigee() {
    final UUID salle = creerSalle();
    evenement(salle, "christophe willem", "62");
    evenement(salle, "autre artiste", "93");

    controle.verifier();
    assertEquals(List.of("salle_multi_departements"), actifs());

    jdbc.update("DELETE FROM evenements WHERE dept = '62'", Map.of());
    controle.verifier();
    assertEquals(List.of(), actifs());
  }

  @Test
  void verifier_salleContamineeSuivie_signaleLImpactUtilisateur() {
    final UUID salle = creerSalle();
    evenement(salle, "christophe willem", "62");
    evenement(salle, "autre artiste", "93");
    jdbc.update(
        "INSERT INTO users (id, username, email, must_change_credentials)"
            + " VALUES ('u1', 'u1', 'u1@test.fr', true)",
        Map.of());
    jdbc.update(
        "INSERT INTO user_salles (user_id, salle_id) VALUES ('u1', CAST(:id AS uuid))",
        Map.of("id", salle.toString()));

    controle.verifier();
    controle.verifier();

    assertEquals(List.of("salle_multi_departements", "salle_suivie_contaminee"), actifs());
  }

  private void sessionAnonyme(final int numero) {
    final String id = String.format("%036d", numero);
    jdbc.update(
        "INSERT INTO spring_session (primary_id, session_id, creation_time, last_access_time,"
            + " max_inactive_interval, expiry_time)"
            + " VALUES (:id, :id, 1, 1, 2592000, (extract(epoch FROM now()) * 1000) + 100000000)",
        Map.of("id", id));
  }

  @Test
  void verifier_sessionsAnonymesAuDessusDuSeuil_signaleEtRefermeEnDessous() {
    for (int i = 1; i <= ControleInvariantsComplementaires.SEUIL_SESSIONS_ANONYMES + 1; i++) {
      sessionAnonyme(i);
    }

    controle.verifier();
    assertEquals(List.of("sessions_anonymes_nombreuses"), actifs());

    jdbc.update("DELETE FROM spring_session", Map.of());
    controle.verifier();
    assertEquals(List.of(), actifs());
  }

  private UUID evenementHeure(final UUID salle, final String artiste, final String heure) {
    return jdbc.queryForObject(
        "INSERT INTO evenements (artiste_norm, date, heure, salle_norm, salle_id, dept)"
            + " VALUES (:artiste, CURRENT_DATE + 30, CAST(:heure AS time), 'x',"
            + " CAST(:salle AS uuid), '75') RETURNING id",
        Map.of("artiste", artiste, "heure", heure, "salle", salle.toString()),
        UUID.class);
  }

  private void observer(final UUID evenement, final String source) {
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, url, artiste_brut, salle_brut)"
            + " VALUES (CAST(:id AS uuid), CAST(:source AS source_concert), :url, 'a', 's')",
        Map.of("id", evenement.toString(), "source", source, "url", "u-" + evenement + source));
  }

  @Test
  void verifier_memeArtisteMemeSoirDansDeuxSallesDeLaMemeCommune_signaleLaSeance() {
    final UUID alhambra = creerSalle();
    final UUID bataclan =
        jdbc.queryForObject(
            "INSERT INTO salles (salle_cle, nom, nom_norm, ville, dept) VALUES ('bataclan',"
                + " 'Bataclan', 'bataclan', 'Paris', '75') RETURNING id",
            Map.of(),
            UUID.class);
    observer(evenementHeure(alhambra, "dead poet society", "20:00"), "ticketmaster");
    observer(evenementHeure(bataclan, "dead poet society", "20:00"), "ticketmaster");

    controle.verifier();

    assertEquals(List.of("seance_dans_deux_salles"), actifs());
  }

  private UUID salleAvecPosition(final String cle, final double latitude, final double longitude) {
    return jdbc.queryForObject(
        "INSERT INTO salles (salle_cle, nom, nom_norm, ville, dept, latitude, longitude)"
            + " VALUES (:cle, :cle, :cle, 'Paris', '75', :lat, :lon) RETURNING id",
        Map.of("cle", cle, "lat", latitude, "lon", longitude),
        UUID.class);
  }

  // Deux théâtres de Paris à plus de 5 km : deux productions du même titre.
  @Test
  void verifier_memeTitreMemeSoirDansDeuxSallesEloigneesDeLaMemeVille_neSignaleRien() {
    final UUID abc = salleAvecPosition("abc theatre", 48.8700, 2.3480);
    final UUID madeleine = salleAvecPosition("theatre de la madeleine", 48.9000, 2.2800);
    observer(evenementHeure(abc, "cendrillon", "14:30"), "eventim");
    observer(evenementHeure(madeleine, "cendrillon", "14:30"), "ticketmaster");

    controle.verifier();

    assertEquals(List.of(), actifs());
  }

  // Dead Poet Society : Alhambra et Bataclan, à environ 1 km.
  @Test
  void verifier_memeTitreMemeSoirDansDeuxSallesProchesDeLaMemeVille_signaleLaSeance() {
    final UUID alhambra = salleAvecPosition("alhambra", 48.8650, 2.3680);
    final UUID bataclan = salleAvecPosition("bataclan", 48.8630, 2.3700);
    observer(evenementHeure(alhambra, "dead poet society", "20:00"), "ticketmaster");
    observer(evenementHeure(bataclan, "dead poet society", "20:00"), "eventim");

    controle.verifier();

    assertEquals(List.of("seance_dans_deux_salles"), actifs());
  }

  // Casse-Noisette : un musical et un ballet au titre identique, deux produits Eventim distincts.
  @Test
  void verifier_memeTitreDansDeuxSallesProchesAvecDeuxProduitsEventim_neSignaleRien() {
    final UUID boussole = salleAvecPosition("la boussole", 48.8650, 2.3680);
    final UUID treizieme = salleAvecPosition("le 13e art", 48.8630, 2.3700);
    observer(evenementHeure(boussole, "casse noisette", "16:00"), "eventim");
    observer(evenementHeure(treizieme, "casse noisette", "15:00"), "eventim");

    controle.verifier();

    assertEquals(List.of(), actifs());
  }

  // Théâtre de l'Essaïon : deux salles internes, des spectacles différents au même créneau.
  @Test
  void verifier_salleAvecPlusieursCreneauxDoubles_neSignaleAucunCreneauDouble() {
    final UUID essaion = creerSalle();
    for (int jour = 1; jour <= 4; jour++) {
      for (final String titre : List.of("spectacle a " + jour, "spectacle b " + jour)) {
        final UUID id =
            jdbc.queryForObject(
                "INSERT INTO evenements (artiste_norm, date, heure, salle_norm, salle_id, dept)"
                    + " VALUES (:titre, CURRENT_DATE + :jour, '14:20', 'x',"
                    + " CAST(:salle AS uuid), '75') RETURNING id",
                Map.of("titre", titre, "jour", jour, "salle", essaion.toString()),
                UUID.class);
        observer(id, "eventim");
      }
    }

    controle.verifier();

    assertEquals(List.of(), actifs());
  }

  @Test
  void verifier_memeSalleDeuxHeuresProchesDeuxSources_signaleLaSeance() {
    final UUID salle = creerSalle();
    observer(evenementHeure(salle, "sting", "18:30"), "ticketmaster");
    observer(evenementHeure(salle, "sting", "16:00"), "eventim");

    controle.verifier();

    assertEquals(List.of("seance_dans_deux_salles"), actifs());
  }

  @Test
  void verifier_memeSalleDeuxFiches_nommeUneSeuleSalleDansLeSignalement() {
    final UUID salle = creerSalle();
    observer(evenementHeure(salle, "sting", "18:30"), "ticketmaster");
    observer(evenementHeure(salle, "sting", "16:00"), "eventim");

    controle.verifier();

    assertEquals(
        1L,
        jdbc.queryForObject(
            "SELECT count(*) FROM signalements_matching WHERE type = 'seance_dans_deux_salles'"
                + " AND jsonb_exists(details, 'salle') AND NOT jsonb_exists(details, 'salles')",
            Map.of(),
            Long.class));
  }

  @Test
  void verifier_memeSalleDeuxSeancesDeLaMemeBilletterie_neSignaleRien() {
    final UUID salle = creerSalle();
    observer(evenementHeure(salle, "exposition", "10:00"), "eventim");
    observer(evenementHeure(salle, "exposition", "11:30"), "eventim");

    controle.verifier();

    assertEquals(List.of(), actifs());
  }

  @Test
  void verifier_matineeEtSoireeEloignees_neSignaleRien() {
    final UUID salle = creerSalle();
    observer(evenementHeure(salle, "spectacle", "14:00"), "ticketmaster");
    observer(evenementHeure(salle, "spectacle", "20:30"), "ticketmaster");

    controle.verifier();

    assertEquals(List.of(), actifs());
  }

  @Test
  void verifier_adresseDHommageSurFicheRattachee_signaleLHommage() {
    final UUID salle = creerSalle();
    evenement(salle, "ac dc", "75");
    final UUID artiste =
        jdbc.queryForObject(
            "INSERT INTO artistes (nom, nom_norm) VALUES ('AC/DC', 'ac dc') RETURNING id",
            Map.of(),
            UUID.class);
    jdbc.update(
        "UPDATE evenements SET artiste_id = CAST(:a AS uuid) WHERE artiste_norm = 'ac dc'",
        Map.of("a", artiste.toString()));
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, url, artiste_brut, salle_brut)"
            + " SELECT id, 'eventim', 'https://eventim.fr/ac-dc-live-tribute-1', 'a', 's'"
            + " FROM evenements",
        Map.of());

    controle.verifier();
    assertEquals(List.of("hommage_rattache_artiste"), actifs());

    jdbc.update("UPDATE evenements SET artiste_id = NULL", Map.of());
    controle.verifier();
    assertEquals(List.of(), actifs());
  }

  @Test
  void verifier_seanceAnnuleeParUneSourceEtVendueParLAutre_signaleLAnnulation() {
    final UUID salle = creerSalle();
    evenement(salle, "drag race", "34");
    final UUID evenement =
        jdbc.queryForObject(
            "SELECT id FROM evenements WHERE artiste_norm = 'drag race'", Map.of(), UUID.class);
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, url, artiste_brut, salle_brut, statut)"
            + " VALUES (CAST(:id AS uuid), 'eventim', 'u1', 'a', 's', 'cancelled'),"
            + " (CAST(:id AS uuid), 'ticketmaster', 'u2', 'a', 's', 'onsale')",
        Map.of("id", evenement.toString()));

    controle.verifier();
    assertEquals(List.of("annulation_une_billetterie"), actifs());

    // Ticketmaster ne repasse qu'une fois par semaine sur une salle.
    jdbc.update("UPDATE observations SET updated_at = now() - interval '7 days'", Map.of());
    controle.verifier();
    assertEquals(List.of("annulation_une_billetterie"), actifs());

    jdbc.update("UPDATE observations SET statut = 'cancelled'", Map.of());
    controle.verifier();
    assertEquals(List.of(), actifs());
  }

  @Test
  void verifier_toutUnServicePushEnEchecDepuisDesJours_signaleLaPanne() {
    for (final String id : List.of("p1", "p2")) {
      jdbc.update(
          "INSERT INTO users (id, username, email, must_change_credentials)"
              + " VALUES (:id, :id, :id || '@test.fr', true)",
          Map.of("id", id));
      jdbc.update(
          "INSERT INTO push_abonnements (user_id, endpoint, p256dh, auth, echecs_consecutifs,"
              + " premier_echec_le) VALUES (:id, 'https://fcm.googleapis.com/' || :id, 'k', 'a',"
              + " 8, now() - interval '6 days')",
          Map.of("id", id));
    }

    controle.verifier();
    assertEquals(List.of("envois_push_en_panne"), actifs());

    jdbc.update(
        "UPDATE push_abonnements SET dernier_envoi_reussi_le = now() WHERE user_id = 'p1'",
        Map.of());
    controle.verifier();
    assertEquals(List.of(), actifs());
  }

  @Test
  void verifier_secretTotpEnClair_signaleLeCompteSeulement() {
    jdbc.update(
        "INSERT INTO users (id, username, email, must_change_credentials, two_factor_secret)"
            + " VALUES ('t1', 't1', 't1@test.fr', true, 'JBSWY3DPEHPK3PXPJBSWY3DPEHPK3PXP'),"
            + " ('t2', 't2', 't2@test.fr', true, :chiffre)",
        Map.of("chiffre", "A".repeat(4) + "bcd".repeat(20)));

    controle.verifier();

    assertEquals(List.of("secret_totp_non_chiffre"), actifs());
    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT count(*) FROM signalements_matching WHERE type = 'secret_totp_non_chiffre'"
                + " AND resolu_le IS NULL",
            Map.of(),
            Integer.class));
  }

  @Test
  void verifier_compteActiveSansIdentifiantDeConnexion_signaleUneIncoherence() {
    jdbc.update(
        "INSERT INTO users (id, username, email, must_change_credentials)"
            + " VALUES ('u2', 'u2', 'u2@test.fr', false)",
        Map.of());

    controle.verifier();

    assertEquals(List.of("comptes_incoherents"), actifs());
  }

  // Élysée Montmartre réparti hors du Galabru, puis recréé sur le Galabru par son lieu
  // Ticketmaster resté en place.
  @Test
  void verifier_concertRecreeSurUneSalleDeclareeDistincte_signaleLeConcertRecent() {
    final UUID galabru = creerSalle();
    final UUID elysee =
        jdbc.queryForObject(
            "INSERT INTO salles (salle_cle, nom, nom_norm, ville, dept) VALUES ('elysee',"
                + " 'Élysée Montmartre', 'elysee montmartre', 'Paris', '75') RETURNING id",
            Map.of(),
            UUID.class);
    jdbc.update(
        "INSERT INTO salles_paires_distinctes (salle_a, salle_b) SELECT"
            + " LEAST(CAST(:a AS uuid), CAST(:b AS uuid)), GREATEST(CAST(:a AS uuid), CAST(:b AS"
            + " uuid))",
        Map.of("a", galabru.toString(), "b", elysee.toString()));
    evenement(elysee, "gaz coombes", "75");
    evenement(galabru, "gaz coombes", "75");

    controle.verifier();

    assertEquals(List.of("concert_double_salles_distinctes"), actifs());
  }

  private void evenementAvecSource(
      final UUID salle, final String artiste, final String heure, final String source) {
    final UUID id =
        jdbc.queryForObject(
            "INSERT INTO evenements (artiste_norm, date, heure, salle_norm, salle_id, dept)"
                + " VALUES (:artiste, CURRENT_DATE + 30, CAST(:heure AS time), 'madeleine',"
                + " CAST(:salle AS uuid), '75') RETURNING id",
            Map.of("artiste", artiste, "heure", heure, "salle", salle.toString()),
            UUID.class);
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, url, artiste_brut, salle_brut) VALUES"
            + " (CAST(:id AS uuid), CAST(:source AS source_concert), :url, :artiste, 'Madeleine')",
        Map.of(
            "id",
            id.toString(),
            "source",
            source,
            "url",
            "https://" + source + "/" + id,
            "artiste",
            artiste));
  }

  private void plusieursCreneauxDoubles(
      final UUID salle, final String titreA, final String titreB) {
    for (final String heure : List.of("18:00", "19:00", "20:00", "21:00")) {
      evenementAvecSource(salle, titreA, heure, "eventim");
      evenementAvecSource(salle, titreB, heure, "eventim");
    }
  }

  // Madeleine : plusieurs créneaux doubles, mais deux variantes du même programme à chacun.
  @Test
  void verifier_salleAGrosVolumeAvecVariantesDuMemeProgramme_signale() {
    plusieursCreneauxDoubles(
        creerSalle(),
        "les 4 saisons de vivaldi ave maria celebres adagios",
        "extraits ave maria les 4 saisons de vivaldi");

    controle.verifier();

    assertEquals(4, actifs().size(), "un signalement par créneau");
    assertTrue(actifs().stream().allMatch("creneau_double_meme_source"::equals));
  }

  // Théâtre à plusieurs salles : des spectacles différents au même instant, légitimes.
  @Test
  void verifier_salleAGrosVolumeAvecSpectaclesDifferents_neSignaleRien() {
    plusieursCreneauxDoubles(creerSalle(), "le bourgeois gentilhomme", "cyrano de bergerac");

    controle.verifier();

    assertEquals(List.of(), actifs());
  }

  // Gymnase, Théâtre Libre : un seul créneau double suffit quand l'administrateur a déclaré la
  // salle à plusieurs scènes.
  @Test
  void verifier_salleDeclareeAPlusieursScenesSpectaclesDifferents_neSignaleRien() {
    final UUID salle = creerSalle();
    declarerPlusieursScenes(salle);
    evenementAvecSource(salle, "le fantome de lopera", "19:00", "eventim");
    evenementAvecSource(salle, "christmas cheer", "19:00", "eventim");

    controle.verifier();

    assertEquals(List.of(), actifs());
  }

  // Mélo d'Amélie, Baiser Salé : un vrai conflit reste signalé dans une salle déclarée.
  @Test
  void verifier_salleDeclareeAPlusieursScenesVariantesDuMemeProgramme_signale() {
    final UUID salle = creerSalle();
    declarerPlusieursScenes(salle);
    evenementAvecSource(
        salle, "les 4 saisons de vivaldi ave maria celebres adagios", "20:00", "eventim");
    evenementAvecSource(salle, "extraits ave maria les 4 saisons de vivaldi", "20:00", "eventim");

    controle.verifier();

    assertEquals(List.of("creneau_double_meme_source"), actifs());
  }

  private void declarerPlusieursScenes(final UUID salle) {
    jdbc.update(
        "UPDATE salles SET plusieurs_scenes = true WHERE id = CAST(:id AS uuid)",
        Map.of("id", salle.toString()));
  }

  // L'église de la Madeleine : deux programmes Eventim pour un seul concert du soir.
  @Test
  void verifier_deuxFichesEventimAuMemeCreneau_signaleSansFusionner() {
    final UUID salle = creerSalle();
    evenementAvecSource(salle, "les 4 saisons de vivaldi", "20:00", "eventim");
    evenementAvecSource(salle, "vivaldi ave maria concerto adagios", "20:00", "eventim");

    controle.verifier();

    assertEquals(List.of("creneau_double_meme_source"), actifs());
    assertEquals(2L, jdbc.queryForObject("SELECT count(*) FROM evenements", Map.of(), Long.class));
  }

  private void statuer(final String artiste, final String statut) {
    jdbc.update(
        "UPDATE evenements SET statut = :statut WHERE artiste_norm = :artiste",
        Map.of("statut", statut, "artiste", artiste));
  }

  @Test
  void verifier_creneauDoubleDontUneSeanceEstAnnulee_seRefermePuisRevientSiRemiseEnVente() {
    final UUID salle = creerSalle();
    evenementAvecSource(salle, "le presbytere", "20:30", "eventim");
    evenementAvecSource(salle, "marilyn live", "20:30", "eventim");
    controle.verifier();
    assertEquals(List.of("creneau_double_meme_source"), actifs());

    statuer("marilyn live", "cancelled");
    controle.verifier();
    assertEquals(List.of(), actifs());

    statuer("marilyn live", "onsale");
    controle.verifier();
    assertEquals(List.of("creneau_double_meme_source"), actifs());
  }

  @Test
  void verifier_seanceAnnuleeDansUneDesDeuxSalles_neSignaleRien() {
    final UUID salle = creerSalle();
    observer(evenementHeure(salle, "dead poet society", "20:00"), "ticketmaster");
    final UUID annulee = evenementHeure(salle, "dead poet society", "21:00");
    observer(annulee, "eventim");
    controle.verifier();
    assertEquals(List.of("seance_dans_deux_salles"), actifs());

    jdbc.update("UPDATE evenements SET statut = 'cancelled' WHERE id = :id", Map.of("id", annulee));
    controle.verifier();
    assertEquals(List.of(), actifs());
  }

  // Les paires que la fusion nocturne réunit ne sont pas des anomalies.
  @Test
  void verifier_seanceDuSiteEtDUneBilletterieFusionnable_neSignaleRien() {
    final UUID salle = creerSalle();
    for (final String heure : List.of("16:30", "20:30")) {
      evenementAvecSource(salle, "jacques gamblin", heure, "eventim");
      evenementAvecSource(salle, "ou va le son quand il nous quitte", heure, "site_salle");
    }

    controle.verifier();

    assertEquals(List.of(), actifs());
  }

  @Test
  void verifier_seanceDuSiteEtDUneBilletterieIndecise_signaleJusquALaDecision() {
    final UUID salle = creerSalle();
    for (final String heure : List.of("16:00", "17:00", "18:00", "19:00")) {
      evenementAvecSource(salle, "spectacle un", heure, "ticketmaster");
      evenementAvecSource(salle, "autre piece", heure, "ticketmaster");
    }
    evenementAvecSource(salle, "la flute enchantee", "20:30", "eventim");
    evenementAvecSource(salle, "marlaguette", "20:30", "site_salle");

    controle.verifier();
    assertEquals(List.of("seance_site_et_billetterie"), actifs());

    jdbc.update(
        "UPDATE signalements_matching SET resolu_le = now(), resolu_manuellement = true", Map.of());
    controle.verifier();
    assertEquals(List.of(), actifs());
  }

  // Deux fiches eventim au même créneau, résolues à la main puis revues le lendemain.
  @Test
  void verifier_creneauDoubleResoluParUnAdmin_neEstPlusSignaleTantQueLaPaireNeChangePas() {
    final UUID salle = creerSalle();
    evenementAvecSource(salle, "le presbytere", "20:30", "eventim");
    evenementAvecSource(salle, "marilyn live", "20:30", "eventim");

    controle.verifier();
    assertEquals(List.of("creneau_double_meme_source"), actifs());

    jdbc.update(
        "UPDATE signalements_matching SET resolu_le = now(), resolu_manuellement = true", Map.of());
    controle.verifier();

    assertEquals(List.of(), actifs());
  }

  // Un contrôle qui se referme de lui-même ne vaut pas décision : l'anomalie qui revient
  // est signalée de nouveau.
  @Test
  void verifier_creneauDoubleRefermeAutomatiquementPuisRevenu_estSignaleDeNouveau() {
    final UUID salle = creerSalle();
    evenementAvecSource(salle, "le presbytere", "20:30", "eventim");
    evenementAvecSource(salle, "marilyn live", "20:30", "eventim");
    controle.verifier();
    jdbc.update("UPDATE signalements_matching SET resolu_le = now()", Map.of());

    controle.verifier();

    assertEquals(List.of("creneau_double_meme_source"), actifs());
  }

  private void produitEventim(
      final UUID salle, final String artiste, final String heure, final String produit) {
    final UUID id =
        jdbc.queryForObject(
            "INSERT INTO evenements (artiste_norm, date, heure, salle_norm, salle_id, dept)"
                + " VALUES (:artiste, CURRENT_DATE + 30, CAST(:heure AS time), 'madeleine',"
                + " CAST(:salle AS uuid), '75') RETURNING id",
            Map.of("artiste", artiste, "heure", heure, "salle", salle.toString()),
            UUID.class);
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, url, artiste_brut, salle_brut) VALUES"
            + " (CAST(:id AS uuid), 'eventim', :url, :artiste, 'Madeleine')",
        Map.of(
            "id",
            id.toString(),
            "url",
            "https://www.eventim.fr/event/" + artiste.replace(' ', '-') + "-" + produit,
            "artiste",
            artiste));
  }

  @Test
  void verifier_memeProduitEventimSurTroisFichesDHeuresVoisines_signaleSansFusionner() {
    final UUID salle = creerSalle();
    produitEventim(salle, "boleros", "20:00", "22000001");
    produitEventim(salle, "boleros soiree", "20:15", "22000001");
    produitEventim(salle, "boleros gala", "20:30", "22000001");

    controle.verifier();

    assertEquals(java.util.Set.of("produit_eventim_double"), java.util.Set.copyOf(actifs()));
    assertEquals(3L, jdbc.queryForObject("SELECT count(*) FROM evenements", Map.of(), Long.class));
  }

  // Zimmer90 : la même fiche reçoit un doublon, recréé par le cycle, trois nuits de suite.
  @Test
  void verifier_ficheQuiRecoitUnDoublonTroisNuits_estSignalee() {
    final UUID salle = creerSalle();
    final UUID cible = evenementHeure(salle, "zimmer90", "20:00");
    for (int jour = 1; jour <= 3; jour++) {
      jdbc.update(
          "INSERT INTO logs_admin (ts, niveau, source, message, meta) VALUES"
              + " (now() - make_interval(days => :jour), 'info', 'reconciliation-nocturne', 'm',"
              + " CAST(:meta AS jsonb))",
          Map.of("jour", jour, "meta", "{\"evenementCible\": \"" + cible + "\"}"));
    }

    controle.verifier();

    assertEquals(List.of("fusion_nocturne_repetee"), actifs());
  }

  @Test
  void verifier_ficheQuiRecoitUnDoublonUneSeuleNuit_neSignaleRien() {
    final UUID salle = creerSalle();
    final UUID cible = evenementHeure(salle, "zimmer90", "20:00");
    jdbc.update(
        "INSERT INTO logs_admin (ts, niveau, source, message, meta) VALUES"
            + " (now(), 'info', 'reconciliation-nocturne', 'm', CAST(:meta AS jsonb))",
        Map.of("meta", "{\"evenementCible\": \"" + cible + "\"}"));

    controle.verifier();

    assertEquals(List.of(), actifs());
  }

  @Test
  void verifier_ficheAvecProduitDePrestation_estSignalee() {
    final UUID salle = creerSalle();
    final UUID celine = evenementHeure(salle, "celine dion", "20:00");
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, url, artiste_brut, salle_brut) VALUES"
            + " (CAST(:id AS uuid), 'ticketmaster',"
            + " 'https://www.ticketmaster.fr/fr/manifestation/prestation-hospitalite-celine-dion-billet/idmanif/1',"
            + " 'Celine Dion', 'Arena')",
        Map.of("id", celine.toString()));

    controle.verifier();

    assertEquals(List.of("produit_prestation_visible"), actifs());
  }

  // Flashdance à Pleyel : deux séances du même jour sous une seule adresse de produit.
  @Test
  void verifier_memeProduitEventimPourUneMatineeEtUneSoiree_neSignaleRien() {
    final UUID salle = creerSalle();
    produitEventim(salle, "flashdance", "13:30", "21040341");
    produitEventim(salle, "flashdance le musical", "17:30", "21040341");

    controle.verifier();

    assertEquals(List.of(), actifs());
  }

  private UUID creerSalleNommee(final String cle) {
    return jdbc.queryForObject(
        "INSERT INTO salles (salle_cle, nom, nom_norm, ville, dept)"
            + " VALUES (:cle, :cle, :cle, 'Lyon', '69') RETURNING id",
        Map.of("cle", cle),
        UUID.class);
  }

  private void ficheObservee(final UUID salle, final String dept, final int joursSansVue) {
    final UUID id =
        jdbc.queryForObject(
            "INSERT INTO evenements (artiste_norm, date, heure, salle_norm, salle_id, dept)"
                + " VALUES (:artiste, CURRENT_DATE + 30, '20:00', 'madeleine',"
                + " CAST(:salle AS uuid), :dept) RETURNING id",
            Map.of(
                "artiste", "fiche " + UUID.randomUUID(), "salle", salle.toString(), "dept", dept),
            UUID.class);
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, url, artiste_brut, salle_brut,"
            + " updated_at) VALUES (CAST(:id AS uuid), 'ticketmaster', :url, 'a', 's',"
            + " now() - make_interval(days => :jours))",
        Map.of("id", id.toString(), "url", "https://tm/" + id, "jours", joursSansVue));
  }

  @Test
  void verifier_ficheDeDepartementSuiviSansObservationRecente_signaleLesFichesFigees() {
    final UUID salle = creerSalle();
    jdbc.update(
        "INSERT INTO users (id, username, email, must_change_credentials)"
            + " VALUES ('u3', 'u3', 'u3@test.fr', true)",
        Map.of());
    jdbc.update(
        "INSERT INTO user_config (user_id, departements) VALUES ('u3', ARRAY['75']::text[])",
        Map.of());
    ficheObservee(salle, "75", 20);

    controle.verifier();

    assertEquals(List.of("fiches_figees"), actifs());
  }

  @Test
  void verifier_ficheFigeeLaPlusTardiveDeSaSalle_estDistingueeCommeHorsHorizon() {
    final UUID salle = creerSalle();
    jdbc.update(
        "INSERT INTO users (id, username, email, must_change_credentials)"
            + " VALUES ('u3', 'u3', 'u3@test.fr', true)",
        Map.of());
    jdbc.update(
        "INSERT INTO user_config (user_id, departements) VALUES ('u3', ARRAY['75']::text[])",
        Map.of());
    ficheObservee(salle, "75", 20);
    jdbc.update("UPDATE evenements SET date = CURRENT_DATE + 400", Map.of());
    final UUID recente =
        jdbc.queryForObject(
            "INSERT INTO evenements (artiste_norm, date, heure, salle_norm, salle_id, dept)"
                + " VALUES ('recente', CURRENT_DATE + 100, '20:00', 'x', CAST(:s AS uuid), '75')"
                + " RETURNING id",
            Map.of("s", salle.toString()),
            UUID.class);
    observer(recente, "eventim");

    controle.verifier();

    assertEquals(
        "1",
        jdbc.queryForObject(
            "SELECT details->>'horsHorizon' FROM signalements_matching"
                + " WHERE type = 'fiches_figees' AND resolu_le IS NULL",
            Map.of(),
            String.class));
  }

  @Test
  void verifier_ficheFigeeHorsPerimetreOuRecente_neSignaleRien() {
    final UUID salle = creerSalle();
    jdbc.update(
        "INSERT INTO users (id, username, email, must_change_credentials)"
            + " VALUES ('u3', 'u3', 'u3@test.fr', true)",
        Map.of());
    jdbc.update(
        "INSERT INTO user_config (user_id, departements) VALUES ('u3', ARRAY['75']::text[])",
        Map.of());
    ficheObservee(salle, "75", 3);
    ficheObservee(creerSalleNommee("lyon"), "69", 40);

    controle.verifier();

    assertEquals(List.of(), actifs());
  }

  @Test
  void verifier_salleSansVilleAvecConcertsAVenir_signaleEtRefermeUneFoisLaVilleRenseignee() {
    final UUID salle =
        jdbc.queryForObject(
            "INSERT INTO salles (salle_cle, nom, nom_norm, dept) VALUES ('casino du gosier',"
                + " 'Casino du Gosier', 'casino du gosier', '971') RETURNING id",
            Map.of(),
            UUID.class);
    evenement(salle, "artiste gosier", "971");

    controle.verifier();
    assertEquals(List.of("salle_sans_ville"), actifs());

    jdbc.update("UPDATE salles SET ville = 'Le Gosier'", Map.of());
    controle.verifier();
    assertEquals(List.of(), actifs());
  }

  @Test
  void verifier_deuxFichesDeSourcesDifferentesAuMemeCreneau_neSignalePasCeType() {
    final UUID salle = creerSalle();
    evenementAvecSource(salle, "spectacle a", "20:00", "eventim");
    evenementAvecSource(salle, "spectacle b", "20:00", "ticketmaster");

    controle.verifier();

    assertEquals(List.of(), actifs());
  }

  @Test
  void verifier_troisFichesAuMemeCreneau_neSignalePas() {
    final UUID salle = creerSalle();
    evenementAvecSource(salle, "a", "20:00", "eventim");
    evenementAvecSource(salle, "b", "20:00", "eventim");
    evenementAvecSource(salle, "c", "20:00", "eventim");

    controle.verifier();

    assertEquals(List.of(), actifs());
  }

  @Test
  void verifier_donneesSaines_aucunSignalement() {
    evenement(creerSalle(), "artiste", "75");

    assertEquals(0, controle.verifier());
    assertEquals(List.of(), actifs());
  }

  private void compteAvecMatch(
      final boolean emailActif, final String ageMatch, final String ageConcert) {
    jdbc.update(
        "INSERT INTO users (id, email, role, display_username, must_change_credentials)"
            + " VALUES ('u1', 'u1@test.fr', CAST('user' AS role_utilisateur), 'u1', true)",
        Map.of());
    jdbc.update(
        "INSERT INTO user_config (user_id, frequence_notifications, notif_artistes,"
            + " notif_artistes_push) VALUES ('u1', 'quotidien', :email, NOT :email)",
        Map.of("email", emailActif));
    final UUID artiste =
        jdbc.queryForObject(
            "INSERT INTO artistes (nom, nom_norm) VALUES ('A', 'a') RETURNING id",
            Map.of(),
            UUID.class);
    jdbc.update(
        "INSERT INTO user_artistes (user_id, artiste_affiche, artiste_id)"
            + " VALUES ('u1', 'A', CAST(:artiste AS uuid))",
        Map.of("artiste", artiste.toString()));
    final UUID concert =
        jdbc.queryForObject(
            "INSERT INTO evenements (artiste_norm, date, salle_norm, artiste_id, first_seen)"
                + " VALUES ('a', CURRENT_DATE + 30, 'salle', CAST(:artiste AS uuid),"
                + " now() - CAST(:age AS interval)) RETURNING id",
            Map.of("artiste", artiste.toString(), "age", ageConcert),
            UUID.class);
    jdbc.update(
        "INSERT INTO user_matches (user_id, concert_id, cree_le)"
            + " VALUES ('u1', CAST(:concert AS uuid), now() - CAST(:age AS interval))",
        Map.of("concert", concert.toString(), "age", ageMatch));
  }

  @Test
  void verifier_envoiEnAttenteAvecEmailActif_signaleAvecLaDateDuRapprochement() {
    compteAvecMatch(true, "3 days", "60 days");

    controle.verifier();

    assertEquals(List.of("notifications_non_envoyees"), actifs());
    assertEquals(
        // Date lue dans la ligne insérée : indépendante de l'horloge de la JVM et de minuit.
        jdbc.queryForObject(
            "SELECT min(cree_le)::date::text FROM user_matches", Map.of(), String.class),
        jdbc.queryForObject(
            "SELECT details->>'plusAncien' FROM signalements_matching"
                + " WHERE type = 'notifications_non_envoyees'",
            Map.of(),
            String.class));
  }

  // Concert connu de longue date, artiste suivi aujourd'hui : le délai n'est pas écoulé.
  @Test
  void verifier_artisteSuiviRecemment_aucunSignalement() {
    compteAvecMatch(true, "1 hour", "60 days");

    controle.verifier();

    assertEquals(List.of(), actifs());
  }

  // Compte sans canal joignable : seul l'utilisateur peut agir, déjà averti.
  @Test
  void verifier_pushSansAppareil_aucunSignalement() {
    compteAvecMatch(false, "3 days", "60 days");

    controle.verifier();

    assertEquals(List.of(), actifs());
  }

  private void artiste(final String nom, final String nomNorm) {
    jdbc.update(
        "INSERT INTO artistes (nom, nom_norm) VALUES (:nom, :norm)",
        Map.of("nom", nom, "norm", nomNorm));
  }

  @Test
  void verifier_deuxArtistesAuMemeNomSansEspaces_signaleEtRefermeUneFoisFusionnes() {
    jdbc.update("DELETE FROM artistes", Map.of());
    artiste("Krash Karma", "krash karma");
    artiste("Krashkarma", "krashkarma");

    controle.verifier();
    assertEquals(List.of("artistes_meme_nom_sans_espaces"), actifs());

    jdbc.update("DELETE FROM artistes WHERE nom_norm = 'krashkarma'", Map.of());
    controle.verifier();
    assertEquals(List.of(), actifs());
  }

  @Test
  void verifier_artistesDeNomsDistincts_neSignaleRien() {
    jdbc.update("DELETE FROM artistes", Map.of());
    artiste("Radiohead", "radiohead");
    artiste("Krashkarma", "krashkarma");

    controle.verifier();

    assertEquals(List.of(), actifs());
  }

  @Test
  void verifier_paireDejaExamineeParUnAdmin_neEstPlusSignalee() {
    jdbc.update("DELETE FROM artistes", Map.of());
    artiste("Krash Karma", "krash karma");
    artiste("Krashkarma", "krashkarma");
    controle.verifier();
    jdbc.update(
        "UPDATE signalements_matching SET resolu_le = now()"
            + " WHERE type = 'artistes_meme_nom_sans_espaces'",
        Map.of());

    controle.verifier();

    assertEquals(List.of(), actifs());
  }

  @Test
  void verifier_troisFichesEnAbsenceDansUneSalle_signaleLaSallePuisSeReferme() {
    final UUID salle = creerSalle();
    for (int i = 0; i < 3; i++) {
      evenement(salle, "artiste " + i, "75");
    }
    jdbc.update("UPDATE evenements SET absences_consecutives = 6", Map.of());

    controle.verifier();
    assertEquals(List.of("salle_fiches_en_absence"), actifs());

    jdbc.update("UPDATE evenements SET absences_consecutives = 0", Map.of());
    controle.verifier();
    assertEquals(List.of(), actifs());
  }

  @Test
  void verifier_fichesEnAbsenceDejaAnnulees_neComptentPas() {
    final UUID salle = creerSalle();
    for (int i = 0; i < 3; i++) {
      evenement(salle, "artiste " + i, "75");
    }
    jdbc.update("UPDATE evenements SET absences_consecutives = 6", Map.of());
    statuer("artiste 0", "cancelled");

    controle.verifier();

    assertEquals(List.of(), actifs());
  }

  // Deux fiches d'une salle pour un même artiste, à des jours voisins, avec une observation
  // Eventim et un plateau de `invites` artistes commun.
  private UUID soireeDeFestival(final UUID salle, final int jour, final int invites) {
    final UUID id =
        jdbc.queryForObject(
            "INSERT INTO evenements (artiste_norm, date, salle_norm, salle_id, dept)"
                + " VALUES ('ultra vomit', CURRENT_DATE + :jour, 'parc', CAST(:salle AS uuid), '85')"
                + " RETURNING id",
            Map.of("jour", jour, "salle", salle.toString()),
            UUID.class);
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, url, artiste_brut, salle_brut)"
            + " VALUES (CAST(:id AS uuid), 'eventim', :url, 'Ultra Vomit', 'Parc')",
        Map.of("id", id.toString(), "url", "https://eventim.example/" + id));
    for (int i = 0; i < invites; i++) {
      jdbc.update(
          "INSERT INTO evenement_artistes (evenement_id, artiste_norm, artiste_nom)"
              + " VALUES (CAST(:id AS uuid), :nom, :nom)",
          Map.of("id", id.toString(), "nom", "invite " + i));
    }
    return id;
  }

  @Test
  void verifier_memePlateauDeuxJoursVoisins_signaleLaFichePlusRecentePuisSeReferme() {
    final UUID salle = creerSalle();
    soireeDeFestival(salle, 30, 6);
    final UUID recente = soireeDeFestival(salle, 31, 6);
    jdbc.update(
        "UPDATE evenements SET first_seen = now() + interval '1 hour' WHERE id = CAST(:id AS uuid)",
        Map.of("id", recente.toString()));

    controle.verifier();

    assertEquals(List.of("plateau_identique_jours_voisins"), actifs());
    assertEquals(
        recente,
        jdbc.queryForObject(
            "SELECT entite_id FROM signalements_matching WHERE resolu_le IS NULL",
            Map.of(),
            UUID.class));

    jdbc.update("UPDATE evenements SET date_a_confirmer = true", Map.of());
    controle.verifier();
    assertEquals(List.of(), actifs());
  }

  @Test
  void verifier_plateauCourtOuJoursEloignes_neSignaleRien() {
    final UUID salle = creerSalle();
    soireeDeFestival(salle, 30, 3);
    soireeDeFestival(salle, 31, 3);
    soireeDeFestival(salle, 60, 6);

    controle.verifier();

    assertEquals(List.of(), actifs());
  }

  @Test
  void verifier_salleSansPositionDejaEssayee_signaleEtSeRefermeUneFoisPositionnee() {
    final UUID salle = creerSalle();
    evenement(salle, "artiste a", "75");
    jdbc.update("UPDATE salles SET latitude = NULL, longitude = NULL", Map.of());

    controle.verifier();
    assertEquals(List.of(), actifs());

    jdbc.update("UPDATE salles SET position_cherchee_le = now()", Map.of());
    controle.verifier();
    assertEquals(List.of("salle_sans_position"), actifs());

    jdbc.update("UPDATE salles SET latitude = 48.85, longitude = 2.35", Map.of());
    controle.verifier();
    assertEquals(List.of(), actifs());
  }

  private UUID suivre(final String artiste) {
    final UUID id =
        jdbc.queryForObject(
            "SELECT id FROM evenements WHERE artiste_norm = :artiste",
            Map.of("artiste", artiste),
            UUID.class);
    jdbc.update(
        "INSERT INTO users (id, username, email, must_change_credentials)"
            + " VALUES ('suiveur', 'suiveur', 'suiveur@test.fr', true) ON CONFLICT DO NOTHING",
        Map.of());
    jdbc.update(
        "INSERT INTO user_matches (user_id, concert_id) VALUES ('suiveur', CAST(:id AS uuid))",
        Map.of("id", id.toString()));
    return id;
  }

  @Test
  void verifier_ficheSuivieEnAbsenceDepuisDeuxJours_signaleLaFichePuisSeReferme() {
    final UUID salle = creerSalle();
    evenement(salle, "kpop demon hunters", "92");
    final UUID fiche = suivre("kpop demon hunters");
    jdbc.update("UPDATE evenements SET absences_consecutives = 21", Map.of());

    controle.verifier();
    assertEquals(List.of("fiche_suivie_en_absence"), actifs());

    jdbc.update("UPDATE evenements SET absences_consecutives = 0", Map.of());
    controle.verifier();
    assertEquals(List.of(), actifs(), "la fiche rafraîchie referme le signalement " + fiche);
  }

  @Test
  void verifier_ficheEnAbsenceSansSuiveurOuRecemmentAbsente_neSignaleRien() {
    final UUID salle = creerSalle();
    evenement(salle, "sans suiveur", "92");
    evenement(salle, "suivie recente", "92");
    suivre("suivie recente");
    jdbc.update(
        "UPDATE evenements SET absences_consecutives = 21 WHERE artiste_norm = 'sans suiveur'",
        Map.of());
    jdbc.update(
        "UPDATE evenements SET absences_consecutives = 3 WHERE artiste_norm = 'suivie recente'",
        Map.of());

    controle.verifier();

    assertEquals(List.of(), actifs());
  }

  @Test
  void verifier_deuxFichesEnAbsenceOuFichesMaintenues_neSignaleRien() {
    final UUID salle = creerSalle();
    for (int i = 0; i < 3; i++) {
      evenement(salle, "artiste " + i, "75");
    }
    jdbc.update(
        "UPDATE evenements SET absences_consecutives = 6 WHERE artiste_norm <> 'artiste 2'",
        Map.of());
    controle.verifier();
    assertEquals(List.of(), actifs());

    jdbc.update(
        "UPDATE evenements SET absences_consecutives = 6, maintenu_le = now()"
            + " WHERE artiste_norm = 'artiste 2'",
        Map.of());
    jdbc.update(
        "UPDATE evenements SET maintenu_le = now() WHERE artiste_norm = 'artiste 0'", Map.of());
    controle.verifier();
    assertEquals(List.of(), actifs());
  }

  @Test
  void verifier_nomQuiPerdUneLettreLatineALaNormalisation_signaleEtRefermeUneFoisCorrige() {
    final UUID salle = creerSalle();
    final UUID fiche = evenementHeure(salle, "stra e", "20:00");
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, url, artiste_brut, salle_brut)"
            + " VALUES (:id, 'eventim', 'u-lettre', 'Straße', 's')",
        Map.of("id", fiche));

    controle.verifier();

    assertTrue(actifs().contains("cle_normalisee_lettre_perdue"));

    jdbc.update(
        "UPDATE observations SET artiste_brut = 'Strasse' WHERE url = 'u-lettre'", Map.of());
    controle.verifier();

    assertTrue(!actifs().contains("cle_normalisee_lettre_perdue"));
  }

  @Test
  void verifier_nomAvecLigatureEtAccents_neSignaleAucuneLettrePerdue() {
    final UUID salle = creerSalle();
    final UUID fiche = evenementHeure(salle, "boeuf a l usine", "20:00");
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, url, artiste_brut, salle_brut)"
            + " VALUES (:id, 'eventim', 'u-ligature', 'Bœuf à l’Usine', 's')",
        Map.of("id", fiche));

    controle.verifier();

    assertTrue(!actifs().contains("cle_normalisee_lettre_perdue"));
  }

  @Test
  void verifier_salleSansDepartementAvecFicheAVenir_signaleEtRefermeUneFoisSituee() {
    final UUID salle = creerSalle();
    jdbc.update("UPDATE salles SET dept = NULL WHERE id = :id", Map.of("id", salle));
    evenementHeure(salle, "marguerite", "20:00");

    controle.verifier();

    assertTrue(actifs().contains("salle_sans_departement"));

    jdbc.update("UPDATE salles SET dept = '57' WHERE id = :id", Map.of("id", salle));
    controle.verifier();

    assertTrue(!actifs().contains("salle_sans_departement"));
  }

  @Test
  void verifier_salleAvecDepartement_neSignaleRien() {
    final UUID salle = creerSalle();
    jdbc.update("UPDATE salles SET dept = '75' WHERE id = :id", Map.of("id", salle));
    evenementHeure(salle, "suzane", "20:00");

    controle.verifier();

    assertTrue(!actifs().contains("salle_sans_departement"));
  }

  // Ticketmaster a déplacé la séance d'un an, Eventim publie encore la date d'origine.
  private UUID ficheReportee(final UUID salle) {
    final UUID reportee = evenementHeure(salle, "izia", "20:30");
    jdbc.update(
        "UPDATE evenements SET statut = 'rescheduled', date = CURRENT_DATE + 395"
            + " WHERE id = CAST(:id AS uuid)",
        Map.of("id", reportee.toString()));
    observer(reportee, "ticketmaster");
    final UUID origine = evenementHeure(salle, "izia", "20:30");
    observer(origine, "eventim");
    return origine;
  }

  @Test
  void verifier_dateDOrigineDUnReport_signaleSansAnnuler() {
    final UUID origine = ficheReportee(creerSalle());

    controle.verifier();

    assertEquals(
        List.of(origine.toString()),
        jdbc.queryForList(
            "SELECT CAST(entite_id AS text) FROM signalements_matching"
                + " WHERE type = 'date_origine_report' AND resolu_le IS NULL",
            Map.of(),
            String.class));
    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT count(*) FROM evenements WHERE statut = 'cancelled'", Map.of(), Integer.class));
  }

  @Test
  void verifier_deuxDatesDOriginePossibles_neSignaleAucunReport() {
    final UUID salle = creerSalle();
    ficheReportee(salle);
    final UUID autreDate = evenementHeure(salle, "izia", "20:45");
    jdbc.update(
        "UPDATE evenements SET date = date + 7 WHERE id = CAST(:id AS uuid)",
        Map.of("id", autreDate.toString()));
    observer(autreDate, "eventim");

    controle.verifier();

    assertEquals(false, actifs().contains("date_origine_report"));
  }

  @Test
  void verifier_heureEloigneeDuReport_neSignaleRien() {
    final UUID origine = ficheReportee(creerSalle());
    jdbc.update(
        "UPDATE evenements SET heure = '15:00' WHERE id = CAST(:id AS uuid)",
        Map.of("id", origine.toString()));

    controle.verifier();

    assertEquals(false, actifs().contains("date_origine_report"));
  }
}
