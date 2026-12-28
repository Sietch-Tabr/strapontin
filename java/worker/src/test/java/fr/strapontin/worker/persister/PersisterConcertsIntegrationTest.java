/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.persister;

import static fr.strapontin.worker.ConcertsFusionnes.seuls;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

import fr.strapontin.core.ConcertBrut;
import fr.strapontin.core.ConcertFusionne;
import fr.strapontin.core.IdentifiantLieuEventim;
import fr.strapontin.core.Normalisation;
import fr.strapontin.core.ObservationFusionnee;
import fr.strapontin.core.PositionLieu;
import fr.strapontin.sources.enrichissement.ClientNominatim;
import fr.strapontin.sources.ticketmaster.TicketmasterSource;
import fr.strapontin.worker.AbstractWorkerIntegrationTest;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Tests d'intégration de [PersisterConcerts] avec PostgreSQL réel (Testcontainers).
 *
 * @since 2.0.0
 * @author Kwaite
 */
class PersisterConcertsIntegrationTest extends AbstractWorkerIntegrationTest {

  /**
   * Date relative à "aujourd'hui" (comme RecalculerMatchesServiceIntegrationTest#DATE_FUTURE) —
   * ReconciliateurArtistes.reconcilierArtistes ne charge que les concerts des 7 derniers jours
   * pour la réconciliation inter-jobs ; une date figée finit toujours par sortir de cette
   * fenêtre au fil du temps (constaté sur "2026-06-28", devenu invalide après le 5 juillet).
   */
  private static final String DATE_RECENTE = LocalDate.now().toString();

  @MockitoBean TicketmasterSource ticketmasterSource;
  @MockitoBean ClientNominatim clientNominatim;

  @Autowired private PersisterConcerts persisterConcerts;

  @Autowired private PersisteurConcertsDb persisteurConcertsDb;

  @Autowired private NamedParameterJdbcTemplate jdbc;

  @BeforeEach
  void nettoyerBase() {
    // evenements, pas concerts (une vue) — cascade vers observations et user_matches.
    jdbc.update("DELETE FROM evenements", Map.of());
    jdbc.update("DELETE FROM salle_sources", Map.of());
    jdbc.update("DELETE FROM artiste_sources", Map.of());
    jdbc.update("DELETE FROM salles", Map.of());
    jdbc.update("DELETE FROM artistes", Map.of());
  }

  private static ConcertBrut concertSansUrl(
      final String artiste, final String date, final String salle, final String source) {
    return ConcertBrut.nouveau()
        .artiste(artiste)
        .date(date)
        .heure("20:30")
        .salle(salle)
        .ville("Paris")
        .dept("75")
        .source(source)
        .classification("music")
        .genre("Pop")
        .statut("onsale")
        .construire();
  }

  private static ConcertBrut concertAvecHeure(
      final String artiste,
      final String date,
      final String heure,
      final String salle,
      final String source) {
    return ConcertBrut.nouveau()
        .artiste(artiste)
        .date(date)
        .heure(heure)
        .salle(salle)
        .ville("Paris")
        .dept("75")
        .source(source)
        .classification("music")
        .genre("Pop")
        .statut("onsale")
        .construire();
  }

  private static ConcertBrut concert(
      final String artiste, final String date, final String salle, final String source) {
    return ConcertBrut.nouveau()
        .artiste(artiste)
        .date(date)
        .heure("20:30")
        .salle(salle)
        .ville("Paris")
        .dept("75")
        .url("https://example.com/" + artiste.toLowerCase().replace(" ", "-"))
        .source(source)
        .classification("music")
        .genre("Pop")
        .statut("onsale")
        .construire();
  }

  private static ConcertBrut concertAvecUrl(
      final String artiste,
      final String date,
      final String salle,
      final String source,
      final String url) {
    return ConcertBrut.nouveau()
        .artiste(artiste)
        .date(date)
        .heure("20:30")
        .salle(salle)
        .ville("Paris")
        .dept("75")
        .url(url)
        .source(source)
        .classification("music")
        .genre("Pop")
        .statut("onsale")
        .construire();
  }

  private static ConcertBrut concertAvecSourceId(
      final String artiste,
      final String date,
      final String salle,
      final String salleSourceId,
      final String artisteSourceId) {
    return ConcertBrut.nouveau()
        .artiste(artiste)
        .date(date)
        .heure("20:30")
        .salle(salle)
        .ville("Paris")
        .dept("75")
        .url("https://example.com/" + artiste.toLowerCase().replace(" ", "-"))
        .source("ticketmaster")
        .classification("music")
        .genre("Pop")
        .statut("onsale")
        .salleSourceId(salleSourceId)
        .artisteSourceId(artisteSourceId)
        .construire();
  }

  /**
   * Seed direct d'un événement + son observation — contourne volontairement {@link
   * PersisterConcerts#persisterConcerts} pour reproduire un état déjà en base (résidu, concert
   * existant), équivalent du seed direct {@code INSERT INTO concerts} de l'ancien modèle.
   */
  private UUID seedEvenementAvecObservation(
      final String artiste,
      final String artisteNorm,
      final String date,
      final String heure,
      final String salle,
      final String salleNorm,
      final String dept,
      final UUID salleId,
      final UUID artisteId,
      final String source,
      final String url) {
    final MapSqlParameterSource paramsEvenement =
        new MapSqlParameterSource()
            .addValue("artisteNorm", artisteNorm)
            .addValue("date", date)
            .addValue("heure", heure)
            .addValue("salleNorm", salleNorm)
            .addValue("dept", dept)
            .addValue("salleId", salleId != null ? salleId.toString() : null)
            .addValue("artisteId", artisteId != null ? artisteId.toString() : null);
    final UUID evenementId =
        jdbc.queryForObject(
            "INSERT INTO evenements (artiste_norm, date, heure, salle_norm, dept, salle_id,"
                + " artiste_id)"
                + " VALUES (:artisteNorm, CAST(:date AS date), CAST(:heure AS time), :salleNorm,"
                + " :dept, CAST(:salleId AS uuid), CAST(:artisteId AS uuid)) RETURNING id",
            paramsEvenement,
            UUID.class);
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, url, artiste_brut, salle_brut)"
            + " VALUES (CAST(:evenementId AS uuid), CAST(:source AS source_concert), :url,"
            + " :artiste, :salle)",
        new MapSqlParameterSource()
            .addValue("evenementId", evenementId.toString())
            .addValue("source", source)
            .addValue("url", url)
            .addValue("artiste", artiste)
            .addValue("salle", salle));
    return evenementId;
  }

  @Test
  void persisterConcerts_ficheFautiveDansLeLot_ecrireLesAutresEtSignaleLEchec() {
    final ConcertBrut valide = concert("Julien Clerc", "2098-09-15", "Accor Arena", "ticketmaster");
    final ConcertBrut fautive =
        concert("Autre Artiste", "date-illisible", "Accor Arena", "ticketmaster");

    final PersistanceIncompleteException exception =
        assertThrows(
            PersistanceIncompleteException.class,
            () -> persisterConcerts.persisterConcerts(seuls(List.of(fautive, valide))));

    assertEquals(1, exception.nombreFichesEnEchec());
    assertEquals(1, exception.resultatPartiel().nbInseres());
    final Long count = jdbc.queryForObject("SELECT COUNT(*) FROM concerts", Map.of(), Long.class);
    assertEquals(1L, count);
  }

  @Test
  void persisterConcerts_concertValide_insereEnBase() {
    final List<ConcertBrut> liste =
        List.of(concert("Julien Clerc", "2098-09-15", "Accor Arena", "ticketmaster"));

    final PersisterConcerts.ResultatPersistance res =
        persisterConcerts.persisterConcerts(seuls(liste));

    assertEquals(1, res.nbInseres());
    final Long count = jdbc.queryForObject("SELECT COUNT(*) FROM concerts", Map.of(), Long.class);
    assertEquals(1L, count);
  }

  @Test
  void persisterConcerts_observationAbsorbeeParLeDedoublonnage_rafraichitSaFiche() {
    final ConcertBrut eventim =
        ConcertBrut.nouveau()
            .artiste("Slimane")
            .date("2098-05-11")
            .heure("20:00")
            .salle("Le Dôme")
            .ville("Marseille")
            .dept("13")
            .url("https://eventim.example/22393615")
            .source("eventim")
            .construire();
    persisterConcerts.persisterConcerts(seuls(List.of(eventim)));
    jdbc.update(
        "UPDATE observations SET updated_at = now() - interval '10 days'"
            + " WHERE source = 'eventim'",
        Map.of());
    jdbc.update(
        "UPDATE evenements SET absences_consecutives = 7, updated_at = now() - interval '10 days'",
        Map.of());
    final ConcertBrut ticketmaster =
        ConcertBrut.nouveau()
            .artiste("Vitaa")
            .date("2098-05-11")
            .heure("20:00")
            .salle("Le Dôme")
            .ville("Marseille")
            .dept("13")
            .url("https://tm.example/vitaa")
            .source("ticketmaster")
            .construire();
    final ConcertFusionne fusionne =
        new ConcertFusionne(
            ticketmaster,
            List.of(new ObservationFusionnee("eventim", "https://eventim.example/22393615", null)));

    persisterConcerts.persisterConcerts(List.of(fusionne));

    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT absences_consecutives FROM evenements WHERE artiste_norm = 'slimane'",
            Map.of(),
            Integer.class));
    assertEquals(
        1L,
        jdbc.queryForObject(
            "SELECT count(*) FROM observations WHERE source = 'eventim'"
                + " AND updated_at > now() - interval '1 hour'",
            Map.of(),
            Long.class));
  }

  private static ConcertBrut seanceDuo(
      final String artiste, final String source, final String url) {
    return ConcertBrut.nouveau()
        .artiste(artiste)
        .date("2098-06-30")
        .heure("20:00")
        .salle("Sud de France Arena")
        .ville("Montpellier")
        .dept("34")
        .url(url)
        .source(source)
        .construire();
  }

  // La séance publiée par Eventim sous le second artiste du duo, avant que le principal soit
  // retenu, coexiste avec la fiche Ticketmaster du principal : l'URL corrigée fusionne les deux.
  @Test
  void
      persisterConcerts_urlEventimSousLeSecondArtisteDejaPresenteSousLePrincipal_fusionneLesFiches() {
    final String url = "https://eventim.example/vitaa-slimane-22468";
    persisterConcerts.persisterConcerts(
        seuls(List.of(seanceDuo("Vitaa", "ticketmaster", "https://tm.example/vitaa-1"))));
    persisterConcerts.persisterConcerts(seuls(List.of(seanceDuo("Slimane", "eventim", url))));
    assertEquals(2L, jdbc.queryForObject("SELECT count(*) FROM evenements", Map.of(), Long.class));

    final ConcertBrut principal =
        seanceDuo("Vitaa", "eventim", url)
            .copier()
            .artistesInvites(List.of("Slimane"))
            .construire();
    persisterConcerts.persisterConcerts(seuls(List.of(principal)));

    assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM evenements", Map.of(), Long.class));
    assertEquals(
        "vitaa",
        jdbc.queryForObject("SELECT artiste_norm FROM evenements", Map.of(), String.class));
    assertEquals(
        2L, jdbc.queryForObject("SELECT count(*) FROM observations", Map.of(), Long.class));
  }

  private static ConcertBrut passEventim(final String finDePass) {
    return ConcertBrut.nouveau()
        .artiste("Kyo")
        .date("2098-05-15")
        .salle("Parc de la Villette")
        .ville("Paris")
        .dept("75")
        .url("https://eventim.example/pass-22417874")
        .source("eventim")
        .finDePass(finDePass)
        .construire();
  }

  private boolean dateAConfirmer() {
    return Boolean.TRUE.equals(
        jdbc.queryForObject("SELECT date_a_confirmer FROM concerts", Map.of(), Boolean.class));
  }

  @Test
  void persisterConcerts_passDePlusieursJours_fichePortantDateAConfirmer() {
    persisterConcerts.persisterConcerts(seuls(List.of(passEventim("2098-05-16"))));

    assertTrue(dateAConfirmer());
  }

  // Une date précisée par un billet d'un jour ne redevient jamais « à confirmer » au passage d'un
  // pass.
  @Test
  void persisterConcerts_billetPrecisPuisPass_gardeLaDateConfirmee() {
    persisterConcerts.persisterConcerts(seuls(List.of(passEventim(null))));
    persisterConcerts.persisterConcerts(seuls(List.of(passEventim("2098-05-16"))));

    assertFalse(dateAConfirmer());
  }

  @Test
  void persisterConcerts_produitEventimAnnule_evenementEtObservationAnnules() {
    final ConcertBrut annule =
        ConcertBrut.nouveau()
            .artiste("Drag Race France Live")
            .date("2098-11-10")
            .heure("20:00")
            .salle("Corum")
            .ville("Montpellier")
            .dept("34")
            .url("https://eventim.example/drag-race")
            .source("eventim")
            .statut("cancelled")
            .construire();

    persisterConcerts.persisterConcerts(seuls(List.of(annule)));

    assertEquals(
        "cancelled", jdbc.queryForObject("SELECT statut FROM evenements", Map.of(), String.class));
    assertEquals(
        "cancelled",
        jdbc.queryForObject("SELECT statut FROM observations", Map.of(), String.class));
  }

  private ConcertBrut seanceStatut(final String source, final String statut) {
    return ConcertBrut.nouveau()
        .artiste("Carpenter Brut")
        .date("2098-11-12")
        .heure("20:00")
        .salle("Corum")
        .ville("Montpellier")
        .dept("34")
        .url("https://" + source + ".example/carpenter")
        .source(source)
        .statut(statut)
        .construire();
  }

  private void passer(final String source, final String statut) {
    persisterConcerts.persisterConcerts(seuls(List.of(seanceStatut(source, statut))));
  }

  private String statutFiche() {
    return jdbc.queryForObject("SELECT statut FROM evenements", Map.of(), String.class);
  }

  // La billetterie qui cesse de renvoyer une séance annulée garde une observation en vente.
  @Test
  void persisterConcerts_venteAnterieureALAnnulation_annule() {
    passer("ticketmaster", null);
    jdbc.update("UPDATE observations SET updated_at = now() - interval '5 days'", Map.of());
    passer("eventim", "cancelled");
    passer("eventim", "cancelled");

    assertEquals("cancelled", statutFiche());
  }

  @Test
  void persisterConcerts_venteRevueApresLAnnulation_revientEtResteEnVente() {
    passer("ticketmaster", null);
    passer("eventim", "cancelled");
    passer("ticketmaster", null);

    assertEquals("onsale", statutFiche());

    passer("eventim", "cancelled");

    assertEquals("onsale", statutFiche());
  }

  @Test
  void persisterConcerts_nouvelleAnnulationApresRetourEnVente_annule() {
    passer("ticketmaster", null);
    passer("eventim", "cancelled");
    passer("ticketmaster", null);
    passer("eventim", null);
    jdbc.update("UPDATE observations SET updated_at = now() - interval '1 day'", Map.of());
    jdbc.update("UPDATE evenements SET annule_le = now() - interval '2 days'", Map.of());
    passer("eventim", "cancelled");

    assertEquals("cancelled", statutFiche());
  }

  @Test
  void persisterConcerts_ficheAnnuleePuisVendueAilleurs_revientEnVente() {
    passer("ticketmaster", "cancelled");
    passer("eventim", null);

    assertEquals("onsale", statutFiche());
  }

  @Test
  void persisterConcerts_venteAilleursPlusRevueDepuisHuitJours_annule() {
    passer("eventim", null);
    jdbc.update("UPDATE observations SET updated_at = now() - interval '9 days'", Map.of());
    passer("ticketmaster", "cancelled");

    assertEquals("cancelled", statutFiche());
  }

  @Test
  void persisterConcerts_seanceReporteePuisAnnulee_annule() {
    passer("ticketmaster", "rescheduled");
    passer("ticketmaster", "cancelled");

    assertEquals("cancelled", statutFiche());
  }

  // Une fiche revue par n'importe quel fetch, y compris dans une salle que le comptage par lieu
  // ne couvre pas, n'est plus marquée absente ni à confirmer.
  @Test
  void persisterConcerts_ficheMarqueeAbsenteEtRevue_leveLeMarquage() {
    final ConcertBrut vu =
        concertAvecUrl(
            "Vincent Dedienne",
            "2098-05-04",
            "Théâtre Quintaou",
            "eventim",
            "https://www.eventim.fr/event/dedienne-21898719/");
    persisterConcerts.persisterConcerts(seuls(List.of(vu)));
    jdbc.update(
        "UPDATE evenements SET absences_consecutives = 18, absence_detectee_le = now(),"
            + " suppression_suggeree_le = now()",
        Map.of());

    persisterConcerts.persisterConcerts(seuls(List.of(vu)));

    final Map<String, Object> fiche =
        jdbc.queryForMap(
            "SELECT absences_consecutives, absence_detectee_le, suppression_suggeree_le"
                + " FROM evenements",
            Map.of());
    assertEquals(0, fiche.get("absences_consecutives"));
    assertNull(fiche.get("absence_detectee_le"));
    assertNull(fiche.get("suppression_suggeree_le"));
  }

  // Eventim omet parfois la ville d'un lieu connu (Stade de France) : celle de la salle la
  // remplace, jamais une valeur vide.
  @Test
  void persisterConcerts_sourceSansVilleSurSalleConnue_repriseDeLaVilleDeLaSalle() {
    jdbc.update(
        "INSERT INTO salles (salle_cle, nom, nom_norm, ville, dept)"
            + " VALUES ('stade de france', 'Stade de France', 'stade de france', 'Saint-Denis',"
            + " '93')",
        Map.of());
    final ConcertBrut sansVille =
        ConcertBrut.nouveau()
            .artiste("Niska")
            .date("2098-06-20")
            .heure("20:00")
            .salle("Stade de France")
            .ville(null)
            .dept("93")
            .source("eventim")
            .url("https://www.eventim.fr/event/niska-stade-de-france-1/")
            .construire();

    persisterConcerts.persisterConcerts(seuls(List.of(sansVille)));

    assertEquals(
        "Saint-Denis",
        jdbc.queryForObject(
            "SELECT ville FROM evenements WHERE artiste_norm = 'niska'", Map.of(), String.class));
  }

  @Test
  void persisterConcerts_soireePartagee_enregistreLePlateauSansLArtistePrincipal() {
    final ConcertBrut soiree =
        ConcertBrut.nouveau()
            .artiste("Charlie Winston")
            .date("2098-10-08")
            .heure("20:00")
            .salle("Chapiteau de la Pépinière")
            .ville("Nancy")
            .dept("54")
            .source("ticketmaster")
            .url("https://www.ticketmaster.fr/njp-08")
            .artistesInvites(List.of("Bertrand Belin", "Alain Chamfort", "Charlie Winston"))
            .construire();

    persisterConcerts.persisterConcerts(seuls(List.of(soiree)));
    persisterConcerts.persisterConcerts(seuls(List.of(soiree)));

    assertEquals(
        List.of("alain chamfort", "bertrand belin"),
        jdbc.queryForList(
            "SELECT artiste_norm FROM evenement_artistes ORDER BY artiste_norm",
            Map.of(),
            String.class));
  }

  private void insererSalleAvecCoordonnees(
      final String nom, final double latitude, final double longitude) {
    jdbc.update(
        "INSERT INTO salles (salle_cle, nom, nom_norm, latitude, longitude)"
            + " VALUES (:cle, :nom, :norm, :lat, :lon)",
        new MapSqlParameterSource()
            .addValue("cle", nom.toLowerCase())
            .addValue("nom", nom)
            .addValue("norm", nom.toLowerCase())
            .addValue("lat", latitude)
            .addValue("lon", longitude));
  }

  /**
   * upsertSalleSource (donc la résolution GPS-first) n'est atteint que si le concert porte un
   * salleSourceId — sans lui, la résolution reste bornée à un rapprochement par nom déjà connu
   * (raccrocherSallesParNomNorm), jamais une création. Aucun rapport textuel entre "Zenith
   * Historique Inconnu" et "Salle GPS Existante" — seul le géocodage en dernier recours peut les
   * rapprocher.
   */
  @Test
  void persisterConcerts_salleInconnueGeocodageTrouveSalleProche_reutiliseLaSalleExistante() {
    insererSalleAvecCoordonnees("Salle GPS Existante", 48.8566, 2.3522);
    when(clientNominatim.geocoder("Zenith Historique Inconnu, Paris"))
        .thenReturn(Optional.of(new ClientNominatim.Coordonnees(48.8567, 2.3523)));

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                concertAvecSourceId(
                    "Artiste GPS",
                    "2098-09-20",
                    "Zenith Historique Inconnu",
                    "ticketmaster:venue-gps-1",
                    null))));

    final Long nbSalles = jdbc.queryForObject("SELECT COUNT(*) FROM salles", Map.of(), Long.class);
    assertEquals(1L, nbSalles, "aucune nouvelle salle ne doit être créée");
    final Long nbLiees =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM concerts WHERE salle_norm = 'zenith historique inconnu'"
                + " AND salle_id = (SELECT id FROM salles WHERE nom = 'Salle GPS Existante')",
            Map.of(),
            Long.class);
    assertEquals(1L, nbLiees);
  }

  // Sans nom, un lieu Ticketmaster ne pouvait suivre ses concerts lors d'une répartition.
  @Test
  void persisterConcerts_lieuTicketmaster_enregistreSonNomPublie() {
    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                concertAvecSourceId(
                    "Artiste Libelle",
                    "2098-09-22",
                    "Elysee Montmartre",
                    "ticketmaster:venue-lib-1",
                    null))));

    assertEquals(
        "Elysee Montmartre",
        jdbc.queryForObject(
            "SELECT libelle_source FROM salle_sources WHERE identifiant_externe = 'venue-lib-1'",
            Map.of(),
            String.class));
  }

  @Test
  void persisterConcerts_salleInconnueGeocodageSansSalleProche_creeNouvelleSalleAvecCoordonnees() {
    insererSalleAvecCoordonnees("Salle GPS Lointaine", 43.2965, 5.3698); // Marseille
    when(clientNominatim.geocoder("Zenith Nouveau Lieu, Paris"))
        .thenReturn(Optional.of(new ClientNominatim.Coordonnees(48.8566, 2.3522)));

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                concertAvecSourceId(
                    "Artiste GPS 2",
                    "2098-09-21",
                    "Zenith Nouveau Lieu",
                    "ticketmaster:venue-gps-2",
                    null))));

    final Map<String, Object> salleCreee =
        jdbc.queryForMap(
            "SELECT latitude, longitude FROM salles WHERE nom = 'Zenith Nouveau Lieu'", Map.of());
    assertEquals(48.8566, (Double) salleCreee.get("latitude"), 0.0001);
    assertEquals(2.3522, (Double) salleCreee.get("longitude"), 0.0001);
  }

  @Test
  void persisterConcerts_salleInconnueGeocodageEchoue_creeNouvelleSalleSansCoordonnees() {
    when(clientNominatim.geocoder("Zenith Sans Geocodage, Paris")).thenReturn(Optional.empty());

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                concertAvecSourceId(
                    "Artiste GPS 3",
                    "2098-09-22",
                    "Zenith Sans Geocodage",
                    "ticketmaster:venue-gps-3",
                    null))));

    final Map<String, Object> salleCreee =
        jdbc.queryForMap(
            "SELECT latitude, longitude FROM salles WHERE nom = 'Zenith Sans Geocodage'", Map.of());
    assertNull(salleCreee.get("latitude"));
    assertNull(salleCreee.get("longitude"));
  }

  @Test
  void persisterConcerts_salleInconnue_creeLaSalleAvecLaVilleDuConcert() {
    when(clientNominatim.geocoder("Zenith Avec Ville, Paris")).thenReturn(Optional.empty());

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                concertAvecSourceId(
                    "Artiste Ville",
                    "2098-09-23",
                    "Zenith Avec Ville",
                    "ticketmaster:venue-v",
                    null))));

    assertEquals(
        "Paris",
        jdbc.queryForObject(
            "SELECT ville FROM salles WHERE nom = 'Zenith Avec Ville'", Map.of(), String.class));
  }

  private void creerSalleTm(final String nom, final String salleCle, final String venueId) {
    final UUID id =
        jdbc.queryForObject(
            "INSERT INTO salles (salle_cle, nom, nom_norm, dept) VALUES (:cle, :nom, :cle, '75')"
                + " RETURNING id",
            Map.of("cle", salleCle, "nom", nom),
            UUID.class);
    jdbc.update(
        "INSERT INTO salle_sources (salle_id, source, identifiant_externe)"
            + " VALUES (CAST(:id AS uuid), 'ticketmaster', :venue)",
        Map.of("id", id.toString(), "venue", venueId));
  }

  private static ConcertBrut concertTmDeSalle(
      final String salle, final String venueId, final String url) {
    return ConcertBrut.nouveau()
        .artiste("Zebrahead")
        .date("2098-11-20")
        .heure("20:30")
        .salle(salle)
        .ville("Paris")
        .dept("75")
        .url(url)
        .source("ticketmaster")
        .salleSourceId("ticketmaster:" + venueId)
        .construire();
  }

  private void rattacherObservation(final String url, final String salleBrut) {
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, url, artiste_brut, salle_brut)"
            + " SELECT id, CAST('ticketmaster' AS source_concert), :url, 'Zebrahead', :salle"
            + " FROM evenements",
        Map.of("url", url, "salle", salleBrut));
  }

  private long nombreEvenements() {
    return jdbc.queryForObject("SELECT COUNT(*) FROM evenements", Map.of(), Long.class);
  }

  // Fiche d'un concert déplacé (déjà fusionnée dans l'événement de la nouvelle salle) que la
  // billetterie republie sous l'ancien nom : aucun événement n'est recréé dans l'ancienne salle.
  @Test
  void persisterConcerts_ficheDeLAncienneSalleRepubliee_neRecreePasDEvenement() {
    creerSalleTm("Alhambra", "alhambra", "venueAlh");
    creerSalleTm("La Maroquinerie", "la maroquinerie", "venueMaro");
    persisterConcerts.persisterConcerts(
        seuls(List.of(concertTmDeSalle("Alhambra", "venueAlh", "https://tm/2"))));
    rattacherObservation("https://tm/1", "La Maroquinerie");

    persisterConcerts.persisterConcerts(
        seuls(List.of(concertTmDeSalle("La Maroquinerie", "venueMaro", "https://tm/1"))));

    assertEquals(1, nombreEvenements());
  }

  // Une fiche qui change réellement de salle (vue sous le nom de la salle de l'événement) crée
  // l'événement de la nouvelle salle ; la fusion des concerts déplacés le rattache ensuite.
  @Test
  void persisterConcerts_ficheVueSousLeNomDeLaSalleDeLEvenement_creeLeNouvelEvenement() {
    creerSalleTm("Alhambra", "alhambra", "venueAlh");
    creerSalleTm("La Maroquinerie", "la maroquinerie", "venueMaro");
    persisterConcerts.persisterConcerts(
        seuls(List.of(concertTmDeSalle("Alhambra", "venueAlh", "https://tm/2"))));
    rattacherObservation("https://tm/1", "Alhambra");

    persisterConcerts.persisterConcerts(
        seuls(List.of(concertTmDeSalle("La Maroquinerie", "venueMaro", "https://tm/1"))));

    assertEquals(2, nombreEvenements());
  }

  // « Grand Palais » géocodé en Charente pour un concert du 75 : homonyme, point écarté.
  @Test
  void persisterConcerts_geocodageHorsDuDepartement_creeLaSalleSansCoordonnees() {
    when(clientNominatim.geocoder("Zenith Homonyme Lointain, Paris"))
        .thenReturn(Optional.of(new ClientNominatim.Coordonnees(45.1388794, -0.155064)));

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                concertAvecSourceId(
                    "Artiste GPS 4",
                    "2098-09-23",
                    "Zenith Homonyme Lointain",
                    "ticketmaster:venue-gps-4",
                    null))));

    final Map<String, Object> salleCreee =
        jdbc.queryForMap(
            "SELECT latitude, origine_position FROM salles WHERE nom = 'Zenith Homonyme Lointain'",
            Map.of());
    assertNull(salleCreee.get("latitude"));
    assertNull(salleCreee.get("origine_position"));
  }

  @Test
  void persisterConcerts_upsertConflitMemeArtisteDateSalleHeure_metsAJourPasInsertion() {
    // Même artiste, date, heure et salle → conflit → mise à jour (pas doublon)
    final ConcertBrut v1 = concert("Mika", "2098-07-10", "Olympia", "ticketmaster");
    final ConcertBrut v2 =
        ConcertBrut.nouveau()
            .artiste("Mika")
            .date("2098-07-10")
            .heure("20:30")
            .salle("Olympia")
            .ville("Paris")
            .dept("75")
            .url("https://example.com/mika-v2")
            .source("eventim")
            .classification("music")
            .genre("Pop")
            .construire();

    persisterConcerts.persisterConcerts(seuls(List.of(v1)));
    persisterConcerts.persisterConcerts(seuls(List.of(v2)));

    final Long count = jdbc.queryForObject("SELECT COUNT(*) FROM concerts", Map.of(), Long.class);
    assertEquals(1L, count);
  }

  private static ConcertBrut produitEventim(
      final String titre, final String heure, final String date, final String slug) {
    return ConcertBrut.nouveau()
        .artiste(titre)
        .date(date)
        .heure(heure)
        .salle("Seine Musicale")
        .ville("Boulogne-Billancourt")
        .dept("92")
        .url("https://www.eventim.fr/event/" + slug)
        .source("eventim")
        .classification("music")
        .genre("Danse")
        .construire();
  }

  @Test
  void persisterConcerts_produitEventimTitreEtHeureModifies_garde_uneSeuleFiche() {
    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                produitEventim(
                    "Bejart Ballet Lausanne", "20:30", "2098-03-05", "bejart-22173044"))));
    persisterConcerts.persisterConcerts(
        seuls(List.of(produitEventim("Bolero", "20:00", "2098-03-05", "bolero-22173044"))));

    assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM evenements", Map.of(), Long.class));
    final Map<String, Object> fiche =
        jdbc.queryForMap("SELECT artiste_norm, heure::text AS heure FROM evenements", Map.of());
    assertEquals("bolero", fiche.get("artiste_norm"));
    assertEquals("20:00:00", fiche.get("heure"));
    assertEquals(
        1L, jdbc.queryForObject("SELECT COUNT(*) FROM observations", Map.of(), Long.class));
  }

  @Test
  void persisterConcerts_produitEventimSurFicheDeuxSources_neChangeNiHeureNiTitre() {
    final ConcertBrut ticketmaster =
        ConcertBrut.nouveau()
            .artiste("Bejart Ballet Lausanne")
            .date("2098-03-05")
            .heure("20:30")
            .salle("Seine Musicale")
            .ville("Boulogne-Billancourt")
            .dept("92")
            .url("https://www.ticketmaster.fr/idmanif/1")
            .source("ticketmaster")
            .classification("music")
            .genre("Danse")
            .construire();
    persisterConcerts.persisterConcerts(seuls(List.of(ticketmaster)));
    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                produitEventim(
                    "Bejart Ballet Lausanne", "20:30", "2098-03-05", "bejart-22173044"))));
    persisterConcerts.persisterConcerts(
        seuls(List.of(produitEventim("Bolero", "20:00", "2098-03-05", "bolero-22173044"))));

    assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM evenements", Map.of(), Long.class));
    final Map<String, Object> fiche =
        jdbc.queryForMap("SELECT artiste_norm, heure::text AS heure FROM evenements", Map.of());
    assertEquals("bejart ballet lausanne", fiche.get("artiste_norm"));
    assertEquals("20:30:00", fiche.get("heure"));
    assertEquals(
        2L, jdbc.queryForObject("SELECT COUNT(*) FROM observations", Map.of(), Long.class));
  }

  private static ConcertBrut pageSiteSalle(final String titre, final String url) {
    return ConcertBrut.nouveau()
        .artiste(titre)
        .date("2098-11-07")
        .heure("20:00")
        .salle("Usine a Chapeaux")
        .ville("Rennes")
        .dept("35")
        .url(url)
        .source("site_salle")
        .classification("music")
        .construire();
  }

  @Test
  void persisterConcerts_pageDeSalleAuTitreModifie_garde_uneSeuleFiche() {
    final String url = "https://usineachapeaux.fr/agenda/concert-1";
    persisterConcerts.persisterConcerts(
        seuls(List.of(pageSiteSalle("Blue Katrice x Chandail Chandail x Mona Guba", url))));
    persisterConcerts.persisterConcerts(
        seuls(List.of(pageSiteSalle("Mona Guba x Blue Katrice x Chandail Chandail", url))));

    assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM evenements", Map.of(), Long.class));
    assertEquals(
        "mona guba x blue katrice x chandail chandail",
        jdbc.queryForObject("SELECT artiste_norm FROM evenements", Map.of(), String.class));
  }

  // Le Balajo : « System of a Down - Live Tribute by … » rattaché à l'artiste imité avant que
  // le titre d'hommage soit reconnu.
  @Test
  void persisterConcerts_hommageDejaRattacheAUnArtisteSuivi_detacheEtSupprimeLesMatches() {
    final UUID artisteId =
        jdbc.queryForObject(
            "INSERT INTO artistes (nom, nom_norm) VALUES ('System of a Down', 'system of a down')"
                + " RETURNING id",
            Map.of(),
            UUID.class);
    final UUID evenementId =
        seedEvenementAvecObservation(
            "System of a Down",
            "system of a down",
            "2098-11-18",
            "20:00",
            "Le Balajo",
            "le balajo",
            "75",
            null,
            artisteId,
            "eventim",
            "https://www.eventim.fr/event/system-of-a-down-22026717");
    jdbc.update(
        "INSERT INTO users (id, username, email, must_change_credentials)"
            + " VALUES ('u9', 'u9', 'u9@test.fr', true)",
        Map.of());
    jdbc.update(
        "INSERT INTO user_matches (user_id, concert_id) VALUES ('u9', CAST(:id AS uuid))",
        Map.of("id", evenementId.toString()));

    final ConcertBrut hommage =
        ConcertBrut.nouveau()
            .artiste("System of a Down - Live Tribute by Steeven Corsini")
            .date("2098-11-18")
            .heure("20:00")
            .salle("Le Balajo")
            .ville("Paris")
            .dept("75")
            .url("https://www.eventim.fr/event/system-of-a-down-live-tribute-22026717")
            .source("eventim")
            .classification("music")
            .construire();
    persisterConcerts.persisterConcerts(seuls(List.of(hommage)));

    assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM evenements", Map.of(), Long.class));
    final Map<String, Object> fiche =
        jdbc.queryForMap("SELECT artiste_id, artiste_norm FROM evenements", Map.of());
    assertNull(fiche.get("artiste_id"));
    assertEquals("system of a down live tribute by steeven corsini", fiche.get("artiste_norm"));
    assertEquals(
        0L, jdbc.queryForObject("SELECT COUNT(*) FROM user_matches", Map.of(), Long.class));
  }

  // Fusion nocturne de deux sources : le produit Ticketmaster déjà rattaché à la fiche est
  // retrouvé au passage suivant même si l'heure publiée diffère, aucune fiche n'est recréée.
  @Test
  void persisterConcerts_produitTicketmasterDejaRattacheHeureDifferente_neCreePasDeFiche() {
    final String url = "https://www.ticketmaster.fr/fr/manifestation/ultra-vomit/idmanif/1";
    final ConcertBrut premier =
        ConcertBrut.nouveau()
            .artiste("Ultra Vomit")
            .date("2098-04-24")
            .heure("20:00")
            .salle("Théâtre des Cordeliers")
            .ville("Annonay")
            .dept("07")
            .url(url)
            .source("ticketmaster")
            .classification("music")
            .statut("onsale")
            .construire();
    persisterConcerts.persisterConcerts(seuls(List.of(premier)));

    final ConcertBrut heureDifferente =
        ConcertBrut.nouveau()
            .artiste("Ultra Vomit")
            .date("2098-04-24")
            .heure("20:30")
            .salle("Théâtre des Cordeliers")
            .ville("Annonay")
            .dept("07")
            .url(url)
            .source("ticketmaster")
            .classification("music")
            .statut("onsale")
            .construire();
    persisterConcerts.persisterConcerts(seuls(List.of(heureDifferente)));

    assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM evenements", Map.of(), Long.class));
  }

  // La fiche porte aussi une observation d'une autre source : le rattachement à l'artiste imité
  // tombe quand même au rafraîchissement du produit Eventim.
  @Test
  void persisterConcerts_hommageSurFicheDeuxSources_detacheEtAligneLArtisteNorm() {
    final UUID artisteId =
        jdbc.queryForObject(
            "INSERT INTO artistes (nom, nom_norm) VALUES ('AC/DC', 'ac dc') RETURNING id",
            Map.of(),
            UUID.class);
    final UUID evenementId =
        seedEvenementAvecObservation(
            "AC/DC",
            "ac dc",
            "2098-11-04",
            "20:00",
            "Le Balajo",
            "le balajo",
            "75",
            null,
            artisteId,
            "eventim",
            "https://www.eventim.fr/event/ac-dc-tribute-22026718");
    jdbc.update(
        "INSERT INTO observations (evenement_id, source, url, artiste_brut, salle_brut)"
            + " VALUES (CAST(:id AS uuid), 'ticketmaster', 'https://tm.example/ac-dc', 'AC/DC',"
            + " 'Le Balajo')",
        Map.of("id", evenementId.toString()));

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                ConcertBrut.nouveau()
                    .artiste("AC/DC - Live Tribute - By Smack")
                    .date("2098-11-04")
                    .heure("20:00")
                    .salle("Le Balajo")
                    .ville("Paris")
                    .dept("75")
                    .url("https://www.eventim.fr/event/ac-dc-tribute-22026718")
                    .source("eventim")
                    .classification("music")
                    .construire())));

    assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM evenements", Map.of(), Long.class));
    assertEquals(
        "ac dc live tribute by smack",
        jdbc.queryForObject("SELECT artiste_norm FROM evenements", Map.of(), String.class));
    assertNull(jdbc.queryForObject("SELECT artiste_id FROM evenements", Map.of(), UUID.class));
  }

  @Test
  void persisterConcerts_hommageDejaDetache_gardeSesCorrespondances() {
    final UUID evenementId =
        seedEvenementAvecObservation(
            "AC/DC - Live Tribute - By Smack",
            "ac dc live tribute by smack",
            "2098-11-04",
            "20:00",
            "Le Balajo",
            "le balajo",
            "75",
            null,
            null,
            "eventim",
            "https://www.eventim.fr/event/ac-dc-tribute-22026718");
    jdbc.update("INSERT INTO users (id, email) VALUES ('u1', 'u1@test.fr')", Map.of());
    jdbc.update(
        "INSERT INTO user_matches (user_id, concert_id) VALUES ('u1', CAST(:id AS uuid))",
        Map.of("id", evenementId.toString()));

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                ConcertBrut.nouveau()
                    .artiste("AC/DC - Live Tribute - By Smack")
                    .date("2098-11-04")
                    .heure("20:00")
                    .salle("Le Balajo")
                    .ville("Paris")
                    .dept("75")
                    .url("https://www.eventim.fr/event/ac-dc-tribute-22026718")
                    .source("eventim")
                    .construire())));

    assertEquals(
        1L, jdbc.queryForObject("SELECT COUNT(*) FROM user_matches", Map.of(), Long.class));
    jdbc.update("DELETE FROM users WHERE id = 'u1'", Map.of());
  }

  @Test
  void persisterConcerts_memeProduitEventimAUneAutreDate_creeUneAutreFiche() {
    persisterConcerts.persisterConcerts(
        seuls(List.of(produitEventim("Bolero", "20:30", "2098-03-05", "bolero-22173044"))));
    persisterConcerts.persisterConcerts(
        seuls(List.of(produitEventim("Bolero", "20:30", "2098-03-06", "bolero-22173044"))));

    assertEquals(2L, jdbc.queryForObject("SELECT COUNT(*) FROM evenements", Map.of(), Long.class));
  }

  private void vieillirObservations() {
    jdbc.update("UPDATE observations SET updated_at = now() - interval '3 hours'", Map.of());
  }

  // Keren Ann : la billetterie déplace le produit au lendemain, l'ancienne date n'est plus publiée.
  @Test
  void persisterConcerts_produitEventimDontLaDateChange_suitSaFiche() {
    persisterConcerts.persisterConcerts(
        seuls(List.of(produitEventim("Keren Ann", "20:30", "2098-12-11", "keren-ann-21934489"))));
    vieillirObservations();
    persisterConcerts.persisterConcerts(
        seuls(List.of(produitEventim("Keren Ann", "20:30", "2098-12-12", "keren-ann-21934489"))));

    assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM evenements", Map.of(), Long.class));
    assertEquals(
        "2098-12-12",
        jdbc.queryForObject("SELECT date::text FROM evenements", Map.of(), String.class));
  }

  // Zimmer90 : Eventim publie 18h30, Ticketmaster 20h00, la fiche garde l'heure de Ticketmaster.
  @Test
  void persisterConcerts_produitEventimAHeureEloigneeDeLAutreBilletterie_rejointLaMemeFiche() {
    final ConcertBrut ticketmaster =
        ConcertBrut.nouveau()
            .artiste("Zimmer90")
            .date("2098-11-17")
            .heure("20:00")
            .salle("Seine Musicale")
            .ville("Boulogne-Billancourt")
            .dept("92")
            .url("https://www.ticketmaster.fr/idmanif/zimmer")
            .source("ticketmaster")
            .classification("music")
            .genre("Rap")
            .construire();
    persisterConcerts.persisterConcerts(seuls(List.of(ticketmaster)));
    persisterConcerts.persisterConcerts(
        seuls(List.of(produitEventim("Zimmer90", "20:00", "2098-11-17", "zimmer90-21305058"))));
    vieillirObservations();
    persisterConcerts.persisterConcerts(
        seuls(List.of(produitEventim("Zimmer90", "18:30", "2098-11-17", "zimmer90-21305058"))));

    assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM evenements", Map.of(), Long.class));
    assertEquals(
        "20:00:00",
        jdbc.queryForObject("SELECT heure::text FROM evenements", Map.of(), String.class));
  }

  // Un produit publié deux fois dans le lot, ce sont deux séances : jamais une heure qui a changé.
  @Test
  void persisterConcerts_produitEventimDeDeuxSeancesDansLeLot_garde_deuxFiches() {
    persisterConcerts.persisterConcerts(
        seuls(List.of(produitEventim("Flashdance", "13:30", "2098-05-02", "flashdance-21040341"))));
    vieillirObservations();
    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                produitEventim("Flashdance", "13:30", "2098-05-02", "flashdance-21040341"),
                produitEventim("Flashdance", "21:00", "2098-05-02", "flashdance-21040341"))));

    assertEquals(2L, jdbc.queryForObject("SELECT COUNT(*) FROM evenements", Map.of(), Long.class));
  }

  @Test
  void persisterConcerts_statutPreventeApresDeuxCyclesEventimSuccessifs_resteProtege() {
    // Eventim envoie toujours un statut null : un second cycle Eventim ne doit
    // pas écraser le statut détecté par TM.
    final ConcertBrut viaTm =
        ConcertBrut.nouveau()
            .artiste("Angele")
            .date("2098-11-06")
            .heure("20:30")
            .salle("Zenith")
            .ville("Paris")
            .dept("75")
            .source("ticketmaster")
            .classification("music")
            .genre("Pop")
            .statut("presale")
            .construire();
    final ConcertBrut viaEventim =
        ConcertBrut.nouveau()
            .artiste("Angele")
            .date("2098-11-06")
            .heure("20:30")
            .salle("Zenith")
            .ville("Paris")
            .dept("75")
            .source("eventim")
            .classification("music")
            .genre("Pop")
            .construire();

    persisterConcerts.persisterConcerts(seuls(List.of(viaTm)));
    persisterConcerts.persisterConcerts(seuls(List.of(viaEventim)));
    persisterConcerts.persisterConcerts(seuls(List.of(viaEventim)));

    final String statut =
        jdbc.queryForObject(
            "SELECT statut FROM concerts WHERE artiste_norm = 'angele'", Map.of(), String.class);
    assertEquals("presale", statut);
  }

  @Test
  void persisterConcerts_upsertConflitSalleRenommee_metsAJourSalleNormAvecSalle() {
    // salle_norm suit la meilleure observation aussi au conflit de l'upsert :
    // Ticketmaster, arrivé après Eventim, devient la référence affichée.
    final ConcertBrut v1 = concert("Mika", "2098-07-10", "THEATRE HEBERTOT", "eventim");
    final ConcertBrut v2 =
        ConcertBrut.nouveau()
            .artiste("Mika")
            .date("2098-07-10")
            .heure("20:30")
            .salle("Théâtre du Châtelet")
            .ville("Paris")
            .dept("75")
            .url("https://example.com/mika-v2")
            .source("ticketmaster")
            .classification("music")
            .genre("Pop")
            .construire();

    persisterConcerts.persisterConcerts(seuls(List.of(v1)));
    persisterConcerts.persisterConcerts(seuls(List.of(v2)));

    final Map<String, Object> row =
        jdbc.queryForMap("SELECT salle, salle_norm FROM concerts", Map.of());
    assertEquals("Théâtre du Châtelet", row.get("salle"));
    assertEquals(Normalisation.normaliserTexte("Théâtre du Châtelet"), row.get("salle_norm"));
  }

  @Test
  void persisterConcerts_preferenceArtisteDiacritiques_conserveNomAvecAccents() {
    final List<ConcertBrut> liste =
        List.of(
            ConcertBrut.nouveau()
                .artiste("Julien Dore")
                .date("2098-08-20")
                .heure("20:00")
                .salle("Zenith Paris")
                .ville("Paris")
                .dept("75")
                .source("ticketmaster")
                .classification("music")
                .genre("Pop")
                .construire(),
            ConcertBrut.nouveau()
                .artiste("Julien Doré")
                .date("2098-08-20")
                .heure("20:00")
                .salle("Zénith Paris")
                .ville("Paris")
                .dept("75")
                .source("eventim")
                .classification("music")
                .genre("Pop")
                .construire());

    persisterConcerts.persisterConcerts(seuls(liste));

    final String artiste =
        jdbc.queryForObject(
            "SELECT artiste FROM concerts WHERE artiste_norm = 'julien dore'",
            Map.of(),
            String.class);
    assertEquals("Julien Doré", artiste);
  }

  @Test
  void persisterConcerts_listeVide_retourneIdsVides() {
    final PersisterConcerts.ResultatPersistance res =
        persisterConcerts.persisterConcerts(seuls(List.of()));
    assertEquals(0, res.nbInseres() + res.nbMisAJour());
  }

  @Test
  void persisterConcerts_artisteRenommeAvecSuffixeNumerique_metsAJourPasInsertion() {
    // "Star Academy" -> "Star Academy 1" entre deux fetches TM, même salle/date
    persisterConcerts.persisterConcerts(
        seuls(List.of(concert("Star Academy", DATE_RECENTE, "Accor Arena", "ticketmaster"))));
    persisterConcerts.persisterConcerts(
        seuls(List.of(concert("Star Academy 1", DATE_RECENTE, "Accor Arena", "ticketmaster"))));

    final Long count = jdbc.queryForObject("SELECT COUNT(*) FROM concerts", Map.of(), Long.class);
    assertEquals(1L, count);
  }

  @Test
  void persisterConcerts_artisteRenommeAvecArticleAjoute_metsAJourPasInsertion() {
    // "Comédies Musicales" -> "Les Comédies Musicales" entre deux fetches TM
    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                concert(
                    "Comédies Musicales",
                    "2098-11-19",
                    "Cirque D'Hiver Bouglione",
                    "ticketmaster"))));
    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                concert(
                    "Les Comédies Musicales",
                    "2098-11-19",
                    "Cirque D'Hiver Bouglione",
                    "ticketmaster"))));

    final Long count = jdbc.queryForObject("SELECT COUNT(*) FROM concerts", Map.of(), Long.class);
    assertEquals(1L, count);
  }

  @Test
  void persisterConcerts_artistesDistinctsMemeSalleEtDate_conserveLesDeuxConcerts() {
    persisterConcerts.persisterConcerts(
        seuls(List.of(concert("Pink", DATE_RECENTE, "Accor Arena", "ticketmaster"))));
    persisterConcerts.persisterConcerts(
        seuls(List.of(concert("Pink Floyd", DATE_RECENTE, "Accor Arena", "ticketmaster"))));

    final Long count = jdbc.queryForObject("SELECT COUNT(*) FROM concerts", Map.of(), Long.class);
    assertEquals(2L, count);
  }

  @Test
  void persisterConcerts_salleSourceIdConnu_reutiliseSalleId() {
    // Pré-condition : salle déjà en base avec son UUID source TM
    jdbc.update(
        "INSERT INTO salles (salle_cle, nom, nom_norm) VALUES ('accor arena', 'Accor Arena', 'accor"
            + " arena')",
        Map.of());
    final UUID salleId =
        jdbc.queryForObject(
            "SELECT id FROM salles WHERE salle_cle = 'accor arena'",
            Map.of(),
            (rs, _) -> rs.getObject("id", UUID.class));
    jdbc.update(
        "INSERT INTO salle_sources (salle_id, source, identifiant_externe) VALUES"
            + " (CAST(:uuid AS uuid), 'ticketmaster', 'KovZpaZGFe')",
        Map.of("uuid", salleId.toString()));

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                concertAvecSourceId(
                    "Stromae", "2098-10-01", "Accor Arena", "ticketmaster:KovZpaZGFe", null))));

    final UUID uuidEnBase =
        jdbc.queryForObject(
            "SELECT salle_id FROM concerts WHERE artiste_norm = 'stromae'",
            Map.of(),
            (rs, _) -> rs.getObject("salle_id", UUID.class));
    assertEquals(salleId, uuidEnBase);
  }

  @Test
  void
      persisterConcerts_mappingSalleSourcesIncoherentGeographiquement_ignoreLeMappingEtJournalise() {
    // Un identifiant TM déjà mappé vers une salle d'un autre département que celui du concert
    // entrant doit être écarté plutôt que suivi aveuglément.
    jdbc.update(
        "INSERT INTO salles (salle_cle, nom, nom_norm, dept)"
            + " VALUES ('parc expos quimper', 'Parc Des Expos De Penvillers',"
            + " 'parc des expos de penvillers', '29')",
        Map.of());
    final UUID salleQuimperId =
        jdbc.queryForObject(
            "SELECT id FROM salles WHERE salle_cle = 'parc expos quimper'",
            Map.of(),
            (rs, _) -> rs.getObject("id", UUID.class));
    jdbc.update(
        "INSERT INTO salle_sources (salle_id, source, identifiant_externe) VALUES"
            + " (CAST(:uuid AS uuid), 'ticketmaster', 'rZFSnyZAv1F')",
        Map.of("uuid", salleQuimperId.toString()));

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                ConcertBrut.nouveau()
                    .artiste("Chimène Badi")
                    .date("2099-12-18")
                    .heure("20:30")
                    .salle("Parc Des Expositions Brezillet")
                    .ville("Saint-Brieuc")
                    .dept("22")
                    .url("https://www.ticketmaster.fr/chimene-badi")
                    .source("ticketmaster")
                    .classification("music")
                    .genre("Pop")
                    .statut("onsale")
                    .salleSourceId("ticketmaster:rZFSnyZAv1F")
                    .construire())));

    final UUID salleEnBase =
        jdbc.queryForObject(
            "SELECT salle_id FROM concerts WHERE artiste_norm = 'chimene badi'",
            Map.of(),
            (rs, _) -> rs.getObject("salle_id", UUID.class));
    assertNotEquals(
        salleQuimperId,
        salleEnBase,
        "le mapping salle_sources incohérent (dept 29) ne doit pas être suivi pour un concert"
            + " dept 22");
    // Sans salle dept 22 déjà connue pour absorber le repli flou, une nouvelle salle doit
    // être créée plutôt que de laisser salle_id indéfiniment null.
    assertNotNull(salleEnBase, "le concert ne doit pas rester bloqué sans salle_id");

    final Long nbAvertissements =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM logs_admin WHERE source = 'persistance'"
                + " AND message LIKE '%incohérence géographique%'",
            Map.of(), Long.class);
    assertEquals(1L, nbAvertissements, "l'incohérence doit être journalisée, pas silencieuse");
    final UUID salleMapping =
        jdbc.queryForObject(
            "SELECT salle_id FROM salle_sources WHERE identifiant_externe = 'rZFSnyZAv1F'",
            Map.of(),
            UUID.class);
    assertEquals(salleEnBase, salleMapping, "le mapping rejeté est réassigné, plus recontourné");
  }

  @Test
  void persisterConcerts_mappingIncoherentEtSalleCorrecteDejaConnue_laRattache() {
    // Une salle correcte pour le département entrant existe déjà (cas Chimène Badi réel) —
    // le repli par tokens doit la retrouver sans passer par la création.
    jdbc.update(
        "INSERT INTO salles (salle_cle, nom, nom_norm, dept)"
            + " VALUES ('parc expos quimper', 'Parc Des Expos De Penvillers',"
            + " 'parc des expos de penvillers', '29')",
        Map.of());
    final UUID salleQuimperId =
        jdbc.queryForObject(
            "SELECT id FROM salles WHERE salle_cle = 'parc expos quimper'",
            Map.of(),
            (rs, _) -> rs.getObject("id", UUID.class));
    jdbc.update(
        "INSERT INTO salle_sources (salle_id, source, identifiant_externe) VALUES"
            + " (CAST(:uuid AS uuid), 'ticketmaster', 'rZFSnyZAv1F')",
        Map.of("uuid", salleQuimperId.toString()));
    jdbc.update(
        "INSERT INTO salles (salle_cle, nom, nom_norm, dept)"
            + " VALUES ('parc expos brezillet', 'PARC DES EXPOSITIONS Brezillet ST BRIEUC',"
            + " 'parc des expositions brezillet st brieuc', '22')",
        Map.of());
    final UUID salleBrezilletId =
        jdbc.queryForObject(
            "SELECT id FROM salles WHERE salle_cle = 'parc expos brezillet'",
            Map.of(),
            (rs, _) -> rs.getObject("id", UUID.class));

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                ConcertBrut.nouveau()
                    .artiste("Jerome Commandeur")
                    .date("2099-03-03")
                    .heure("20:30")
                    .salle("Parc Des Expositions Brezillet")
                    .ville("Saint-Brieuc")
                    .dept("22")
                    .url("https://www.ticketmaster.fr/jerome-commandeur")
                    .source("ticketmaster")
                    .classification("music")
                    .genre("Pop")
                    .statut("onsale")
                    .salleSourceId("ticketmaster:rZFSnyZAv1F")
                    .construire())));

    final UUID salleEnBase =
        jdbc.queryForObject(
            "SELECT salle_id FROM concerts WHERE artiste_norm = 'jerome commandeur'",
            Map.of(),
            (rs, _) -> rs.getObject("salle_id", UUID.class));
    assertEquals(salleBrezilletId, salleEnBase);

    final Long nbSalles = jdbc.queryForObject("SELECT COUNT(*) FROM salles", Map.of(), Long.class);
    assertEquals(2L, nbSalles, "aucune salle fantôme créée quand le repli par tokens suffit");
  }

  @Test
  void persisterConcerts_salleRenommee_metAJourNomConserveSalleId() {
    // Scénario Plenitude Arena : même venueId TM, nom différent entre deux fetches
    jdbc.update(
        "INSERT INTO salles (salle_cle, nom, nom_norm)"
            + " VALUES ('paris la defense arena', 'Paris La Défense Arena',"
            + " 'paris la defense arena')",
        Map.of());
    final UUID salleId =
        jdbc.queryForObject(
            "SELECT id FROM salles WHERE salle_cle = 'paris la defense arena'",
            Map.of(),
            (rs, _) -> rs.getObject("id", UUID.class));
    jdbc.update(
        "INSERT INTO salle_sources (salle_id, source, identifiant_externe) VALUES"
            + " (CAST(:uuid AS uuid), 'ticketmaster', 'KovZpbFGFe')",
        Map.of("uuid", salleId.toString()));

    // Fetch avec le nouveau nom
    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                concertAvecSourceId(
                    "Dua Lipa",
                    "2098-11-15",
                    "Plenitude Arena",
                    "ticketmaster:KovZpbFGFe",
                    null))));

    final UUID uuidEnBase =
        jdbc.queryForObject(
            "SELECT salle_id FROM concerts WHERE artiste_norm = 'dua lipa'",
            Map.of(),
            (rs, _) -> rs.getObject("salle_id", UUID.class));
    assertEquals(salleId, uuidEnBase, "le salle_id doit être stable après renommage");

    final String nomMisAJour =
        jdbc.queryForObject(
            "SELECT nom FROM salles WHERE id = CAST(:uuid AS uuid)",
            Map.of("uuid", salleId.toString()),
            String.class);
    assertEquals("Plenitude Arena", nomMisAJour, "le nom de la salle doit être mis à jour");
  }

  @Test
  void persisterConcerts_reconciliationSalle_conserveSalleId() {
    // le salleId ne doit pas être effacé lors de la réconciliation salle
    jdbc.update(
        "INSERT INTO salles (salle_cle, nom, nom_norm) VALUES ('zenith paris', 'Zénith Paris',"
            + " 'zenith paris')",
        Map.of());
    final UUID salleId =
        jdbc.queryForObject(
            "SELECT id FROM salles WHERE salle_cle = 'zenith paris'",
            Map.of(),
            (rs, _) -> rs.getObject("id", UUID.class));
    jdbc.update(
        "INSERT INTO salle_sources (salle_id, source, identifiant_externe)"
            + " VALUES (CAST(:uuid AS uuid), 'ticketmaster', 'KovZpZenith')",
        Map.of("uuid", salleId.toString()));

    // Premier fetch — UUID résolu via salle_sources
    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                concertAvecSourceId(
                    "Mika", "2098-10-10", "Zénith Paris", "ticketmaster:KovZpZenith", null))));

    // Deuxième fetch — variante mineure de nom → réconciliation salle déclenchée
    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                concertAvecSourceId(
                    "Mika", "2098-10-10", "Zenith de Paris", "ticketmaster:KovZpZenith", null))));

    final Long count = jdbc.queryForObject("SELECT COUNT(*) FROM concerts", Map.of(), Long.class);
    assertEquals(1L, count, "la réconciliation ne doit pas créer un doublon");

    final UUID uuidEnBase =
        jdbc.queryForObject(
            "SELECT salle_id FROM concerts WHERE artiste_norm = 'mika'",
            Map.of(),
            (rs, _) -> rs.getObject("salle_id", UUID.class));
    assertEquals(
        salleId, uuidEnBase, "le salle_id ne doit pas être perdu lors de la réconciliation");
  }

  @Test
  void persisterConcerts_salleSourceIdInconnuDeSalleSources_upsertEtAttribueUuid() {
    // une salle absente de salle_sources doit être upsertée automatiquement
    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                concertAvecSourceId(
                    "Stromae", "2098-11-20", "L'Empreinte", "ticketmaster:KovZpEmpreinte", null))));

    final Long nbSalles =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM salles WHERE salle_cle = 'l empreinte'", Map.of(), Long.class);
    assertEquals(1L, nbSalles, "la salle doit être créée dans salles");

    final Long nbSources =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM salle_sources"
                + " WHERE source = 'ticketmaster' AND identifiant_externe = 'KovZpEmpreinte'",
            Map.of(),
            Long.class);
    assertEquals(1L, nbSources, "le mapping source doit être créé dans salle_sources");

    final UUID uuidEnBase =
        jdbc.queryForObject(
            "SELECT salle_id FROM concerts WHERE artiste_norm = 'stromae'",
            Map.of(),
            (rs, _) -> rs.getObject("salle_id", UUID.class));
    assertNotNull(uuidEnBase, "concerts.salle_id doit être rempli après upsert");
  }

  @Test
  void persisterConcerts_salleAvecIdLegacy_reutiliseSalleExistanteSansDoublon() {
    // Salle créée avec un id legacy non normalisé ("La Seine Musicale") : un
    // fetch TM du même nom la retrouve par unaccent(lower(nom)).
    jdbc.update(
        "INSERT INTO salles (salle_cle, nom, nom_norm)"
            + " VALUES ('La Seine Musicale', 'La Seine Musicale', 'La Seine Musicale')",
        Map.of());
    final UUID uuidOriginal =
        jdbc.queryForObject(
            "SELECT id FROM salles WHERE salle_cle = 'La Seine Musicale'",
            Map.of(),
            (rs, _) -> rs.getObject("id", UUID.class));

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                concertAvecSourceId(
                    "Billie Eilish",
                    "2098-11-01",
                    "LA SEINE MUSICALE",
                    "ticketmaster:rZ7SnyZaA4L",
                    null))));

    final Long nbSalles =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM salles WHERE unaccent(lower(nom)) = 'la seine musicale'",
            Map.of(),
            Long.class);
    assertEquals(1L, nbSalles, "aucun doublon ne doit être créé");

    final UUID uuidConcert =
        jdbc.queryForObject(
            "SELECT salle_id FROM concerts WHERE artiste_norm = 'billie eilish'",
            Map.of(),
            (rs, _) -> rs.getObject("salle_id", UUID.class));
    assertEquals(uuidOriginal, uuidConcert, "le concert doit pointer vers la salle originale");

    final Long nbSources =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM salle_sources WHERE source = 'ticketmaster'"
                + " AND identifiant_externe = 'rZ7SnyZaA4L'"
                + " AND salle_id = CAST(:uuid AS uuid)",
            Map.of("uuid", uuidOriginal.toString()),
            Long.class);
    assertEquals(1L, nbSources, "la salle_source TM doit pointer vers la salle originale");
  }

  @Test
  void persisterConcerts_salleSansApostropheAutreSource_reutiliseSalleExistanteSansDoublon() {
    // TM persiste "L'Olympia", Eventim apporte "LOlympia" (identifiant inconnu)
    // : sans le critère squash, une deuxième salle serait créée.
    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                ConcertBrut.nouveau()
                    .artiste("Stromae")
                    .date(DATE_RECENTE)
                    .heure("20:30")
                    .salle("L'Olympia")
                    .ville("Paris")
                    .dept("75")
                    .url("https://example.com/stromae-tm")
                    .source("ticketmaster")
                    .classification("music")
                    .genre("Pop")
                    .statut("onsale")
                    .salleSourceId("ticketmaster:KovZOlympia")
                    .construire())));

    final UUID uuidOriginal =
        jdbc.queryForObject(
            "SELECT id FROM salles WHERE salle_cle = 'l olympia'",
            Map.of(),
            (rs, _) -> rs.getObject("id", UUID.class));
    assertNotNull(uuidOriginal, "la salle TM doit être créée avec la salle_cle normalisée");

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                ConcertBrut.nouveau()
                    .artiste("Stromae")
                    .date("2098-11-21")
                    .heure("20:30")
                    .salle("LOlympia")
                    .ville("Paris")
                    .dept("75")
                    .url("https://example.com/stromae-eventim")
                    .source("eventim")
                    .classification("music")
                    .genre("Pop")
                    .statut("onsale")
                    .salleSourceId("eventim:internal:lolympia")
                    .construire())));

    final Long nbSalles = jdbc.queryForObject("SELECT COUNT(*) FROM salles", Map.of(), Long.class);
    assertEquals(
        1L, nbSalles, "aucune salle dupliquée ne doit être créée pour la variante sans apostrophe");

    final UUID uuidConcertEventim =
        jdbc.queryForObject(
            "SELECT salle_id FROM concerts WHERE artiste_norm = 'stromae' AND date ="
                + " '2098-11-21'",
            Map.of(),
            (rs, _) -> rs.getObject("salle_id", UUID.class));
    assertEquals(
        uuidOriginal,
        uuidConcertEventim,
        "le concert Eventim doit pointer vers la salle TM existante, pas une nouvelle salle");
  }

  @Test
  void persisterConcerts_salleSourceIdNull_rattacheParTokensASalleExistante() {
    // TM omet parfois venue.id : sans identifiant source, repli sur
    // chercherSalleParTokens plutôt que salle_id null.
    jdbc.update(
        "INSERT INTO salles (salle_cle, nom, nom_norm, dept)"
            + " VALUES ('l olympia', 'L''Olympia', 'l olympia', '75')",
        Map.of());
    final UUID uuidOriginal =
        jdbc.queryForObject(
            "SELECT id FROM salles WHERE salle_cle = 'l olympia'",
            Map.of(),
            (rs, _) -> rs.getObject("id", UUID.class));

    persisterConcerts.persisterConcerts(
        seuls(List.of(concertAvecSourceId("AC/DC", "2098-11-25", "LOlympia", null, null))));

    final Long nbSalles = jdbc.queryForObject("SELECT COUNT(*) FROM salles", Map.of(), Long.class);
    assertEquals(1L, nbSalles, "aucune salle dupliquée ne doit être créée sans identifiant source");

    final UUID uuidConcert =
        jdbc.queryForObject(
            "SELECT salle_id FROM concerts WHERE artiste_norm = 'ac dc'",
            Map.of(),
            (rs, _) -> rs.getObject("salle_id", UUID.class));
    assertEquals(
        uuidOriginal, uuidConcert, "le concert sans salleSourceId doit être rattaché par tokens");
  }

  @Test
  void persisterConcerts_nomsDeSalleSansRapportMemeArtisteDateHeureDept_rattacheParCleForte() {
    // Cas réel (Dedienne/Fréjus, Zazie/Sausheim) : Eventim abrège la salle sans
    // rapport avec TM ; artiste, date, heure et dept suffisent.
    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                concertAvecSourceId(
                    "Vincent Dedienne",
                    "2099-05-23",
                    "Le Forum - Salle Gounod",
                    "ticketmaster:leforum",
                    null))));

    final UUID salleTM =
        jdbc.queryForObject(
            "SELECT salle_id FROM concerts WHERE artiste_norm = 'vincent dedienne'",
            Map.of(),
            (rs, _) -> rs.getObject("salle_id", UUID.class));

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                ConcertBrut.nouveau()
                    .artiste("Vincent Dedienne")
                    .date("2099-05-23")
                    .heure("20:30")
                    .salle("Theatre le Forum Frejus")
                    .ville("Paris")
                    .dept("75")
                    .url("https://example.com/dedienne-eventim")
                    .source("eventim")
                    .classification("music")
                    .genre("Pop")
                    .statut("onsale")
                    .salleSourceId("eventim:leforumfrejus")
                    .construire())));

    final Long nbSalles = jdbc.queryForObject("SELECT COUNT(*) FROM salles", Map.of(), Long.class);
    assertEquals(
        1L,
        nbSalles,
        "aucune salle dupliquée ne doit être créée malgré l'absence de" + " tout token commun");

    // Même artiste+date+heure+salle_id que la ligne TM déjà en base : le second persist met à
    // jour cette ligne (ON CONFLICT), il n'en insère pas une seconde.
    final Long nbConcerts =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM concerts WHERE artiste_norm = 'vincent dedienne'",
            Map.of(),
            Long.class);
    assertEquals(1L, nbConcerts, "les deux concerts doivent fusionner sur la même ligne");

    final UUID salleFinale =
        jdbc.queryForObject(
            "SELECT salle_id FROM concerts WHERE artiste_norm = 'vincent dedienne'",
            Map.of(),
            (rs, _) -> rs.getObject("salle_id", UUID.class));
    assertEquals(
        salleTM, salleFinale, "la ligne fusionnée doit pointer vers la salle TM existante");
  }

  @Test
  void persisterConcerts_nomsDeSalleSansRapportDeptDifferent_neRattachePasParCleForte() {
    // Même artiste/date/heure mais département différent : la clé forte ne doit pas fusionner —
    // aucune preuve indépendante que c'est le même évènement réel.
    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                concertAvecSourceId(
                    "Vincent Dedienne",
                    "2099-05-23",
                    "Le Forum - Salle Gounod",
                    "ticketmaster:leforum2",
                    null))));

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                ConcertBrut.nouveau()
                    .artiste("Vincent Dedienne")
                    .date("2099-05-23")
                    .heure("20:30")
                    .salle("Theatre le Forum Frejus")
                    .ville("Lyon")
                    .dept("69")
                    .url("https://example.com/dedienne-eventim-lyon")
                    .source("eventim")
                    .classification("music")
                    .genre("Pop")
                    .statut("onsale")
                    .salleSourceId("eventim:leforumfrejus2")
                    .construire())));

    final Long nbSalles = jdbc.queryForObject("SELECT COUNT(*) FROM salles", Map.of(), Long.class);
    assertEquals(2L, nbSalles, "deux salles distinctes doivent être créées, dept différent");
  }

  @Test
  void
      persisterConcerts_salleHomonymeDeptNullMaisConcertAttacheDeptDifferent_neFusionnePasParTokens() {
    // Salle "Casino Barriere" sans dept dont un concert rattaché la situe à
    // Lille (59) : elle ne doit pas fusionner avec son homonyme de Toulouse.
    final UUID salleLille = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO salles (id, salle_cle, nom, nom_norm, dept)"
            + " VALUES (CAST(:id AS uuid), 'casino barriere', 'Casino - Barriere',"
            + " 'casino barriere', NULL)",
        Map.of("id", salleLille.toString()));
    seedEvenementAvecObservation(
        "Artiste Lille",
        "artiste lille",
        DATE_RECENTE,
        "20:30",
        "Casino Barriere",
        "casino barriere",
        "59",
        salleLille,
        null,
        "ticketmaster",
        null);

    // Nouveau concert homonyme, sans salleSourceId (déclenche chercherSalleParTokens), dept
    // Toulouse (31) — doit être rejeté par le filtre plutôt que fusionné à tort avec Lille.
    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                ConcertBrut.nouveau()
                    .artiste("Artiste Toulouse")
                    .date("2098-11-28")
                    .heure("20:30")
                    .salle("Casino - Barriere")
                    .ville("Toulouse")
                    .dept("31")
                    .url("https://example.com/artiste-toulouse")
                    .source("ticketmaster")
                    .classification("music")
                    .genre("Pop")
                    .statut("onsale")
                    .construire())));

    final UUID salleIdConcertToulouse =
        jdbc.queryForObject(
            "SELECT salle_id FROM concerts WHERE artiste_norm = 'artiste toulouse'",
            Map.of(),
            (rs, _) -> rs.getObject("salle_id", UUID.class));
    assertNotEquals(
        salleLille,
        salleIdConcertToulouse,
        "le concert de Toulouse ne doit pas être rattaché à la salle de Lille malgré"
            + " l'homonymie");
  }

  @Test
  void persisterConcerts_salleExistanteSansDeptNouvelleSourceAvecDept_backfilleLeDept() {
    // Salle créée sans code postal exploitable : une source ultérieure
    // (identifiant inconnu de salle_sources) doit renseigner son dept.
    jdbc.update(
        "INSERT INTO salles (salle_cle, nom, nom_norm, dept)"
            + " VALUES ('accor arena', 'Accor Arena', 'accor arena', NULL)",
        Map.of());

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                concertAvecSourceId(
                    "Julien Clerc", "2098-12-01", "Accor Arena", "ticketmaster:venue-aa", null))));

    final String dept =
        jdbc.queryForObject(
            "SELECT dept FROM salles WHERE salle_cle = 'accor arena'", Map.of(), String.class);
    assertEquals("75", dept, "le dept du concert doit être propagé à la salle existante sans dept");
  }

  @Test
  void persisterConcerts_salleExistanteAvecDeptNouvelleSourceDeptDifferent_neLEcrasePas() {
    // COALESCE : ne doit jamais écraser une valeur déjà connue, même si une source ultérieure
    // apporte un dept différent (concert erroné, salle multi-adresses...).
    jdbc.update(
        "INSERT INTO salles (salle_cle, nom, nom_norm, dept)"
            + " VALUES ('accor arena', 'Accor Arena', 'accor arena', '75')",
        Map.of());

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                ConcertBrut.nouveau()
                    .artiste("Julien Clerc")
                    .date("2098-12-01")
                    .heure("20:30")
                    .salle("Accor Arena")
                    .ville("Lyon")
                    .dept("69")
                    .url("https://example.com/julien-clerc")
                    .source("ticketmaster")
                    .classification("music")
                    .genre("Pop")
                    .statut("onsale")
                    .salleSourceId("ticketmaster:venue-aa")
                    .construire())));

    final String dept =
        jdbc.queryForObject(
            "SELECT dept FROM salles WHERE salle_cle = 'accor arena'", Map.of(), String.class);
    assertEquals("75", dept, "un dept déjà connu ne doit jamais être écrasé");
  }

  @Test
  void persisterConcerts_salleSourceIdNullSansCorrespondance_salleIdResteNull() {
    // Sans salleSourceId ni salle correspondante, aucune salle fantôme n'est
    // créée : salle_id reste null (contrairement à upsertSalleSource).
    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                concertAvecSourceId(
                    "Angele", "2098-11-26", "Salle Totalement Inconnue", null, null))));

    final Long nbSalles = jdbc.queryForObject("SELECT COUNT(*) FROM salles", Map.of(), Long.class);
    assertEquals(0L, nbSalles, "aucune salle ne doit être créée sans identifiant source fiable");

    final UUID salleId =
        jdbc.queryForObject(
            "SELECT salle_id FROM concerts WHERE artiste_norm = 'angele'",
            Map.of(),
            (rs, _) -> rs.getObject("salle_id", UUID.class));
    assertNull(salleId, "salle_id doit rester null sans correspondance trouvée");
  }

  @Test
  void persisterConcerts_sallesEnChaineTransitive_retourneUnSeulConcert() {
    // "olympia", "l olympia", "l olympia paris" : A≈B et B≈C sans A≈C ; la
    // résolution de chaîne les fait converger en un seul concert (URL null).
    final List<ConcertBrut> liste =
        List.of(
            concertSansUrl("Mika", "2098-10-01", "Olympia", "ticketmaster"),
            concertSansUrl("Mika", "2098-10-01", "L'Olympia", "ticketmaster"),
            concertSansUrl("Mika", "2098-10-01", "L'Olympia Paris", "ticketmaster"));

    persisterConcerts.persisterConcerts(seuls(liste));

    final Long count = jdbc.queryForObject("SELECT COUNT(*) FROM concerts", Map.of(), Long.class);
    assertEquals(
        1L, count, "les trois variantes transitives de salle doivent fusionner en un seul concert");
  }

  @Test
  void persisterConcerts_memeVenueIdNomsDifferents_conserveNomAvecDiacritiques() {
    // absorberRenommagesSalles : même salleSourceId avec des noms différents
    // dans un lot, le meilleur score gagne, pas le dernier.
    jdbc.update(
        "INSERT INTO salles (salle_cle, nom, nom_norm) VALUES ('accor arena', 'Accor Arena', 'accor"
            + " arena')",
        Map.of());
    final UUID salleId =
        jdbc.queryForObject(
            "SELECT id FROM salles WHERE salle_cle = 'accor arena'",
            Map.of(),
            (rs, _) -> rs.getObject("id", UUID.class));
    jdbc.update(
        "INSERT INTO salle_sources (salle_id, source, identifiant_externe)"
            + " VALUES (CAST(:uuid AS uuid), 'ticketmaster', 'KovZpAccor')",
        Map.of("uuid", salleId.toString()));

    // Bon nom en premier, mauvais nom en dernier → sans fix, "ACCOR ARENA" aurait gagné.
    final List<ConcertBrut> liste =
        List.of(
            concertAvecSourceId(
                "Mika", "2098-10-01", "Accor Aréna", "ticketmaster:KovZpAccor", null),
            concertAvecSourceId(
                "Coldplay", "2098-10-02", "ACCOR ARENA", "ticketmaster:KovZpAccor", null));

    persisterConcerts.persisterConcerts(seuls(liste));

    final String nomEnBase =
        jdbc.queryForObject(
            "SELECT nom FROM salles WHERE id = CAST(:uuid AS uuid)",
            Map.of("uuid", salleId.toString()),
            String.class);
    assertEquals("Accor Aréna", nomEnBase, "le nom avec diacritiques doit être préféré");
  }

  @Test
  void persisterConcerts_artisteNormVide_rejetteLeConcert() {
    final ConcertBrut concert =
        ConcertBrut.nouveau()
            .artiste("???")
            .date("2098-09-01")
            .salle("Salle")
            .source("ticketmaster")
            .construire();

    final PersisterConcerts.ResultatPersistance res =
        persisterConcerts.persisterConcerts(seuls(List.of(concert)));

    assertEquals(0, res.nbInseres() + res.nbMisAJour());
    final Long count = jdbc.queryForObject("SELECT COUNT(*) FROM concerts", Map.of(), Long.class);
    assertEquals(0L, count);
  }

  @Test
  void persisterConcerts_deuxSeancesHeuresDifferentes_insereDeuxConcerts() {
    // matinée + soirée du même artiste dans la même salle le même jour doivent coexister
    final List<ConcertBrut> liste =
        List.of(
            concertAvecHeure(
                "Tartuffe", "2098-10-10", "14:30", "Comédie-Française", "ticketmaster"),
            concertAvecHeure(
                "Tartuffe", "2098-10-10", "20:00", "Comédie-Française", "ticketmaster"));

    persisterConcerts.persisterConcerts(seuls(liste));

    final Long count = jdbc.queryForObject("SELECT COUNT(*) FROM concerts", Map.of(), Long.class);
    assertEquals(2L, count, "matinée et soirée doivent être deux concerts distincts");
  }

  @Test
  void persisterConcerts_memeUrlArtistesDifferents_unifieArtisteNorm() {
    // "Yael Naim" puis "Solidays 2026" partagent une URL (page festival
    // Eventim) : resoudreParUrl garde l'artiste_norm du premier fetch.
    final String urlFestival =
        "https://www.eventim.fr/event/solidays-2026-hippodrome-de-longchamp-21086080/";

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                concertAvecUrl(
                    "Yael Naim",
                    DATE_RECENTE,
                    "Hippodrome de Longchamp",
                    "eventim",
                    urlFestival))));

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                concertAvecUrl(
                    "Solidays 2026",
                    DATE_RECENTE,
                    "Hippodrome de Longchamp",
                    "eventim",
                    urlFestival))));

    final Long count = jdbc.queryForObject("SELECT COUNT(*) FROM concerts", Map.of(), Long.class);
    assertEquals(1L, count, "les deux concerts avec la même URL doivent fusionner en un seul");

    final String artisteEnBase =
        jdbc.queryForObject("SELECT artiste_norm FROM concerts", Map.of(), String.class);
    assertEquals("yael naim", artisteEnBase, "l'artiste_norm du premier fetch doit être conservé");
  }

  @Test
  void persisterConcerts_memeUrlTicketmasterArtisteCorrige_laLigneCorrigeeRemplaceLAncienne() {
    // "Holiday On Ice" corrompu en "Holiday Nice" par une ancienne résolution
    // Deezer : le fetch suivant doit guérir la ligne, sans forçage.
    final String urlEvenement = "https://www.ticketmaster.fr/event/holiday-on-ice-123456";

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                ConcertBrut.nouveau()
                    .artiste("Holiday Nice")
                    .date(DATE_RECENTE)
                    .heure("20:30")
                    .salle("Zenith Paris - la Villette")
                    .ville("Paris")
                    .dept("75")
                    .url(urlEvenement)
                    .source("ticketmaster")
                    .classification("divers")
                    .statut("onsale")
                    .construire())));

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                ConcertBrut.nouveau()
                    .artiste("Holiday On Ice")
                    .date(DATE_RECENTE)
                    .heure("20:30")
                    .salle("Zenith Paris - la Villette")
                    .ville("Paris")
                    .dept("75")
                    .url(urlEvenement)
                    .source("ticketmaster")
                    .classification("divers")
                    .statut("onsale")
                    .construire())));

    final Long count = jdbc.queryForObject("SELECT COUNT(*) FROM concerts", Map.of(), Long.class);
    assertEquals(1L, count, "l'ancienne ligne corrompue doit être absorbée, pas dupliquée");

    final String artisteEnBase =
        jdbc.queryForObject("SELECT artiste_norm FROM concerts", Map.of(), String.class);
    assertEquals(
        "holiday on ice",
        artisteEnBase,
        "la résolution corrigée du second fetch doit remplacer l'ancienne valeur corrompue");
  }

  @Test
  void persisterConcerts_memeUrlTicketmasterHeureReportee_remplaceLAncienneLigne() {
    // Un report Ticketmaster (même URL, heure changée) doit mettre à jour la ligne existante,
    // pas en créer une nouvelle à côté.
    final String urlEvenement = "https://www.ticketmaster.fr/event/pussycat-dolls-653083";

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                ConcertBrut.nouveau()
                    .artiste("The Pussycat Dolls")
                    .date(DATE_RECENTE)
                    .heure("20:00")
                    .salle("Accor Arena")
                    .ville("Paris")
                    .dept("75")
                    .url(urlEvenement)
                    .source("ticketmaster")
                    .classification("music")
                    .statut("onsale")
                    .construire())));

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                ConcertBrut.nouveau()
                    .artiste("The Pussycat Dolls")
                    .date(DATE_RECENTE)
                    .heure("19:00")
                    .salle("Accor Arena")
                    .ville("Paris")
                    .dept("75")
                    .url(urlEvenement)
                    .source("ticketmaster")
                    .classification("music")
                    .statut("rescheduled")
                    .construire())));

    final Long count = jdbc.queryForObject("SELECT COUNT(*) FROM concerts", Map.of(), Long.class);
    assertEquals(1L, count, "l'ancienne ligne (20h, en vente) doit être absorbée, pas dupliquée");

    final Map<String, Object> ligne =
        jdbc.queryForList("SELECT heure::text, statut::text FROM concerts", Map.of()).get(0);
    assertEquals("19:00:00", ligne.get("heure"), "l'heure reportée doit être conservée");
    assertEquals("rescheduled", ligne.get("statut"), "le statut à jour doit être conservé");
  }

  // Izia à l'Olympia : la date est reportée d'un an, la correspondance déjà notifiée repart.
  @Test
  void persisterConcerts_dateReporteeParTicketmaster_reArmeLaNotificationDeLaCorrespondance() {
    final String url = "https://www.ticketmaster.fr/fr/manifestation/izia/idmanif/653099";
    final ConcertBrut.Constructeur base =
        ConcertBrut.nouveau()
            .artiste("Izia")
            .heure("20:00")
            .salle("Olympia")
            .ville("Paris")
            .dept("75")
            .url(url)
            .source("ticketmaster")
            .classification("music");
    persisterConcerts.persisterConcerts(
        seuls(List.of(base.date("2098-11-18").statut("onsale").construire())));
    final UUID evenementId = jdbc.queryForObject("SELECT id FROM evenements", Map.of(), UUID.class);
    jdbc.update(
        "INSERT INTO users (id, username, email, must_change_credentials)"
            + " VALUES ('u8', 'u8', 'u8@test.fr', true)",
        Map.of());
    jdbc.update(
        "INSERT INTO user_matches (user_id, concert_id, notification_envoyee_le)"
            + " VALUES ('u8', CAST(:id AS uuid), now())",
        Map.of("id", evenementId.toString()));

    persisterConcerts.persisterConcerts(
        seuls(List.of(base.date("2099-11-18").statut("rescheduled").construire())));

    assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM evenements", Map.of(), Long.class));
    assertEquals(
        "2099-11-18",
        jdbc.queryForObject("SELECT date::text FROM evenements", Map.of(), String.class));
    assertNull(
        jdbc.queryForObject(
            "SELECT notification_envoyee_le FROM user_matches",
            Map.of(),
            java.sql.Timestamp.class));
  }

  @Test
  void persisterConcerts_memeUrlTicketmasterMatineeEtSoireeUneAnnulee_neModifiePasLAutre() {
    // Certaines productions (théâtre, cirque) partagent un seul idmanif Ticketmaster pour
    // plusieurs séances le même jour — l'annulation de l'une ne doit jamais toucher l'autre.
    final String urlProduction = "https://www.ticketmaster.fr/event/les-miserables-642735";

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                ConcertBrut.nouveau()
                    .artiste("Les Misérables")
                    .date(DATE_RECENTE)
                    .heure("15:00")
                    .salle("Zenith Paris")
                    .ville("Paris")
                    .dept("75")
                    .url(urlProduction)
                    .source("ticketmaster")
                    .classification("theatre")
                    .statut("onsale")
                    .construire(),
                ConcertBrut.nouveau()
                    .artiste("Les Misérables")
                    .date(DATE_RECENTE)
                    .heure("20:00")
                    .salle("Zenith Paris")
                    .ville("Paris")
                    .dept("75")
                    .url(urlProduction)
                    .source("ticketmaster")
                    .classification("theatre")
                    .statut("onsale")
                    .construire())));

    // Annulation de la seule séance du soir, même URL/date, heure différente des deux existantes.
    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                ConcertBrut.nouveau()
                    .artiste("Les Misérables")
                    .date(DATE_RECENTE)
                    .heure("20:00")
                    .salle("Zenith Paris")
                    .ville("Paris")
                    .dept("75")
                    .url(urlProduction)
                    .source("ticketmaster")
                    .classification("theatre")
                    .statut("cancelled")
                    .construire())));

    final List<String> heures =
        jdbc.queryForList(
            "SELECT heure::text FROM concerts WHERE url = :url ORDER BY heure",
            Map.of("url", urlProduction),
            String.class);
    assertEquals(
        List.of("15:00:00", "20:00:00"),
        heures,
        "la séance de 15h ne doit pas être altérée par l'annulation ambiguë de celle de 20h");
  }

  @Test
  void persisterConcerts_sansArtisteSourceId_resolutionParNomNorm() {
    // Un concert Eventim découvert par lieu ou par ville n'a pas d'artisteSourceId : la
    // résolution doit quand même retrouver l'artiste_id en base par artiste_norm.
    final UUID artisteId = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO artistes (id, nom, nom_norm) VALUES (CAST(:id AS uuid), :nom, :nomNorm)",
        new MapSqlParameterSource()
            .addValue("id", artisteId.toString())
            .addValue("nom", "Mika")
            .addValue("nomNorm", "mika"));

    final ConcertBrut concertSansIdArtiste =
        ConcertBrut.nouveau()
            .artiste("Mika")
            .date("2098-12-10")
            .heure("20:00")
            .salle("Le Zénith Paris")
            .ville("Paris")
            .dept("75")
            .url("https://www.eventim.fr/event/mika-zenith-paris-1")
            .source("eventim")
            .genre("Concert")
            .salleSourceId("eventim:internal:le zenith paris")
            .construire();

    persisterConcerts.persisterConcerts(seuls(List.of(concertSansIdArtiste)));

    final UUID artisteIdEnBase =
        jdbc.queryForObject(
            "SELECT artiste_id FROM concerts WHERE artiste_norm = 'mika'",
            Map.of(),
            (rs, _) -> rs.getObject("artiste_id", UUID.class));
    assertEquals(
        artisteId,
        artisteIdEnBase,
        "artiste_id doit être résolu par nom_norm sans identifiant source");
  }

  @Test
  void persisterConcerts_deuxConcertsSansHeure_fusionne() {
    // deux enregistrements sans heure pour le même (artiste, date, salle) → 1 seul concert
    final List<ConcertBrut> liste =
        List.of(
            concertAvecHeure("Muse", "2098-11-15", null, "Accor Arena", "ticketmaster"),
            concertAvecHeure("Muse", "2098-11-15", null, "Accor Arena", "eventim"));

    persisterConcerts.persisterConcerts(seuls(liste));

    final Long count = jdbc.queryForObject("SELECT COUNT(*) FROM concerts", Map.of(), Long.class);
    assertEquals(
        1L, count, "deux concerts sans heure du même artiste/date/salle doivent fusionner");
  }

  @Test
  void persisterConcerts_memeArtisteMemeDateSalleNormsDifferentsMemeUuid_neLancePasBadSqlGrammar() {
    // Régression : la contrainte porte sur salle_id ; salle_norm comme clé de
    // deduplicerLotReconcilie levait "ON CONFLICT ... second time".
    final UUID salleId = UUID.randomUUID();
    final String salleCle = "salle-test-" + salleId;
    jdbc.update(
        "INSERT INTO salles (id, salle_cle, nom, nom_norm, dept)"
            + " VALUES (CAST(:id AS uuid), :salleCle, :nom, :nomNorm, '75')",
        new MapSqlParameterSource()
            .addValue("id", salleId.toString())
            .addValue("salleCle", salleCle)
            .addValue("nom", "Zénith Paris La Villette")
            .addValue("nomNorm", "zenith paris la villette"));
    jdbc.update(
        "INSERT INTO salle_sources (salle_id, source, identifiant_externe)"
            + " VALUES (CAST(:salleId AS uuid), 'ticketmaster', 'TM_VENUE_001')",
        Map.of("salleId", salleId.toString()));
    jdbc.update(
        "INSERT INTO salle_sources (salle_id, source, identifiant_externe)"
            + " VALUES (CAST(:salleId AS uuid), 'eventim', 'eventim:internal:zenith de paris')",
        Map.of("salleId", salleId.toString()));

    final List<ConcertBrut> liste =
        List.of(
            ConcertBrut.nouveau()
                .artiste("Radiohead")
                .date("2098-11-20")
                .salle("Zenith Paris La Villette")
                .ville("Paris")
                .dept("75")
                .url("https://www.ticketmaster.fr/radiohead")
                .source("ticketmaster")
                .genre("Concert")
                .salleSourceId("tm:TM_VENUE_001")
                .construire(),
            ConcertBrut.nouveau()
                .artiste("Radiohead")
                .date("2098-11-20")
                .salle("Zenith de Paris")
                .ville("Paris")
                .dept("75")
                .url("https://www.eventim.fr/radiohead")
                .source("eventim")
                .genre("Concert")
                .salleSourceId("eventim:internal:zenith de paris")
                .construire());

    assertDoesNotThrow(
        () -> persisterConcerts.persisterConcerts(seuls(liste)),
        "persisterConcerts ne doit pas lever BadSqlGrammarException quand deux concerts ont"
            + " le même salle_id mais des salle_norm différents");

    final Long count = jdbc.queryForObject("SELECT COUNT(*) FROM concerts", Map.of(), Long.class);
    assertEquals(1L, count, "les deux concerts doivent fusionner en un seul via salle_id");
  }

  /**
   * Même artiste_id/date/heure/salle_id mais artiste_norm distinct (TM/Eventim) doit
   * désormais fusionner en un seul événement au moment de la résolution, sans supprimer aucune des
   * deux observations (contrairement à l'ancien supprimerDoublonsParSalleId, qui ne couvrait que
   * les paires TM/Eventim codées en dur et perdait la ligne perdante).
   */
  @Test
  void
      upsertLot_memeArtisteIdSalleIdDateHeureArtisteNormDistinct_fusionneSansPerdreLesObservations() {
    final UUID artisteId = UUID.randomUUID();
    final UUID salleId = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO artistes (id, nom, nom_norm) VALUES (CAST(:id AS uuid), :nom, :nomNorm)",
        new MapSqlParameterSource()
            .addValue("id", artisteId.toString())
            .addValue("nom", "Coldplay")
            .addValue("nomNorm", "coldplay"));
    jdbc.update(
        "INSERT INTO salles (id, salle_cle, nom, nom_norm, dept)"
            + " VALUES (CAST(:id AS uuid), :salleCle, :nom, :nomNorm, '75')",
        new MapSqlParameterSource()
            .addValue("id", salleId.toString())
            .addValue("salleCle", "salle-test-" + salleId)
            .addValue("nom", "Accor Arena")
            .addValue("nomNorm", "accor arena"));

    final LocalDate date = LocalDate.parse("2098-12-05");
    final LocalTime heure = LocalTime.parse("20:00");
    final ValeurConcert viaTm =
        FabriqueValeurConcert.nouveau()
            .artiste("Coldplay")
            .artisteNorm("coldplay")
            .date(date)
            .heure(heure)
            .salle("Accor Arena")
            .salleNorm("accor arena")
            .ville("Paris")
            .dept("75")
            .source("ticketmaster")
            .salleId(salleId)
            .artisteId(artisteId)
            .construire();
    final ValeurConcert viaEventim =
        FabriqueValeurConcert.nouveau()
            .artiste("Cold Play")
            .artisteNorm("cold play")
            .date(date)
            .heure(heure)
            .salle("Accor Arena Eventim")
            .salleNorm("accor arena eventim")
            .ville("Paris")
            .dept("75")
            .source("eventim")
            .salleId(salleId)
            .artisteId(artisteId)
            .construire();

    persisteurConcertsDb.upsertLot(List.of(viaTm, viaEventim));

    final Long nbEvenements =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM evenements WHERE artiste_id = CAST(:id AS uuid)",
            Map.of("id", artisteId.toString()),
            Long.class);
    assertEquals(1L, nbEvenements, "un seul événement malgré artiste_norm distinct");
    final Long nbObservations =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM observations o JOIN evenements e ON e.id = o.evenement_id"
                + " WHERE e.artiste_id = CAST(:id AS uuid)",
            Map.of("id", artisteId.toString()),
            Long.class);
    assertEquals(2L, nbObservations, "les deux observations sont conservées, aucune supprimée");
    final String source =
        jdbc.queryForObject(
            "SELECT source::text FROM concerts WHERE artiste_id = CAST(:id AS uuid)",
            Map.of("id", artisteId.toString()),
            String.class);
    assertEquals(
        "ticketmaster", source, "priorité Ticketmaster sur Eventim pour la référence affichée");
  }

  /**
   * Une fiche package TM (URL /pack/) référence souvent une heure distincte de la fiche
   * principale du même événement réel — la résolution d'événement doit les fusionner
   * malgré cet écart, la fiche non-package servant de référence affichée sans que la fiche
   * package soit perdue (contrairement à l'ancien supprimerDoublonsParSalleId, qui la supprimait).
   */
  @Test
  void persisterConcerts_ficheNormaleEtPackageMemeEvenement_gardeLesDeuxObservations() {
    jdbc.update(
        "INSERT INTO artistes (id, nom, nom_norm) VALUES (gen_random_uuid(), 'Jay Z', 'jay z')",
        Map.of());

    final List<ConcertBrut> liste =
        List.of(
            ConcertBrut.nouveau()
                .artiste("Jay Z")
                .date(DATE_RECENTE)
                .heure("19:00")
                .salle("Stade De France")
                .ville("Saint-Denis")
                .dept("93")
                .url("https://tm.example/jay-z-billet")
                .source("ticketmaster")
                .classification("music")
                .genre("Pop")
                .statut("onsale")
                .salleSourceId("ticketmaster:venue-stade-de-france")
                .construire(),
            ConcertBrut.nouveau()
                .artiste("Jay Z")
                .date(DATE_RECENTE)
                .heure("20:00")
                .salle("Stade De France")
                .ville("Saint-Denis")
                .dept("93")
                .url("https://tm.example/pack/jay-z-vip-billet")
                .source("ticketmaster")
                .classification("music")
                .genre("Pop")
                .salleSourceId("ticketmaster:venue-stade-de-france")
                .construire());

    persisterConcerts.persisterConcerts(seuls(liste));

    final List<Map<String, Object>> lignes =
        jdbc.queryForList("SELECT url FROM concerts WHERE artiste_norm = 'jay z'", Map.of());
    assertEquals(1, lignes.size(), "les deux fiches doivent fusionner en un seul événement");
    assertEquals(
        "https://tm.example/jay-z-billet",
        lignes.get(0).get("url"),
        "la fiche non-package doit l'emporter comme référence affichée");

    final Long nbObservations =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM observations o"
                + " JOIN evenements e ON e.id = o.evenement_id WHERE e.artiste_norm = 'jay z'",
            Map.of(),
            Long.class);
    assertEquals(2L, nbObservations, "la fiche package doit être conservée, pas supprimée");
  }

  /**
   * Cas réel confirmé en production : un artiste que personne ne suit par nom (aucune ligne
   * artistes créée, match uniquement via la salle suivie) reste artiste_id NULL indéfiniment —
   * supprimerDoublonsParSalleId (qui exige artiste_id non nul) ne peut alors jamais fusionner ses
   * doublons ; supprimerDoublonsSansArtisteId doit prendre le relais en comparant artiste_norm.
   */
  @Test
  void persisterConcerts_artisteNonSuiviCoTeteAffiche_fusionneSansArtisteId() {
    final List<ConcertBrut> liste =
        List.of(
            ConcertBrut.nouveau()
                .artiste("Earl Sweatshirt")
                .date(DATE_RECENTE)
                .heure("20:00")
                .salle("Elysee Montmartre")
                .ville("Paris")
                .dept("75")
                .url("https://tm.example/earl-sweatshirt-billet")
                .source("ticketmaster")
                .classification("music")
                .genre("Rap")
                .statut("onsale")
                .salleSourceId("ticketmaster:venue-elysee-montmartre")
                .construire(),
            ConcertBrut.nouveau()
                .artiste("Earl Sweatshirt & Mike")
                .date(DATE_RECENTE)
                .heure("20:00")
                .salle("Elysee Montmartre")
                .ville("Paris")
                .dept("75")
                .url("https://www.eventim.fr/earl-sweatshirt-mike-billet")
                .source("eventim")
                .classification("music")
                .genre("Rap")
                .salleSourceId("ticketmaster:venue-elysee-montmartre")
                .construire());

    persisterConcerts.persisterConcerts(seuls(liste));

    final List<Map<String, Object>> lignes =
        jdbc.queryForList(
            "SELECT url, artiste_id FROM concerts WHERE artiste_norm LIKE 'earl sweatshirt%'",
            Map.of());
    assertEquals(1, lignes.size(), "les deux fiches doivent fusionner malgré artiste_id NULL");
    assertNull(
        lignes.get(0).get("artiste_id"), "aucun utilisateur ne suit cet artiste par nom ici");
  }

  /**
   * Même cas que ci-dessus mais réparti sur deux cycles de fetch distincts (deux appels
   * persisterConcerts séparés, comme en production réelle où TM et Eventim ne sont jamais fetchés
   * à l'instant près) — la réconciliation intra-lot ne peut alors pas absorber le doublon,
   * seul supprimerDoublonsSansArtisteId (cross-cycle, contre la base) le peut.
   */
  @Test
  void persisterConcerts_artisteNonSuiviDeuxCyclesDeFetchDistincts_fusionneSansArtisteId() {
    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                ConcertBrut.nouveau()
                    .artiste("Earl Sweatshirt")
                    .date(DATE_RECENTE)
                    .heure("20:00")
                    .salle("Elysee Montmartre")
                    .ville("Paris")
                    .dept("75")
                    .url("https://tm.example/earl-sweatshirt-billet")
                    .source("ticketmaster")
                    .classification("music")
                    .genre("Rap")
                    .statut("onsale")
                    .salleSourceId("ticketmaster:venue-elysee-montmartre-2")
                    .construire())));

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                ConcertBrut.nouveau()
                    .artiste("Earl Sweatshirt & Mike")
                    .date(DATE_RECENTE)
                    .heure("20:00")
                    .salle("Elysee Montmartre")
                    .ville("Paris")
                    .dept("75")
                    .url("https://www.eventim.fr/earl-sweatshirt-mike-billet-2")
                    .source("eventim")
                    .classification("music")
                    .genre("Rap")
                    .salleSourceId("ticketmaster:venue-elysee-montmartre-2")
                    .construire())));

    final List<Map<String, Object>> lignes =
        jdbc.queryForList(
            "SELECT url FROM concerts WHERE artiste_norm LIKE 'earl sweatshirt%'", Map.of());
    assertEquals(
        1,
        lignes.size(),
        "le second cycle doit fusionner avec la ligne déjà persistée au premier cycle");
  }

  // Salle Jean Tardieu publiée sous une abréviation du complexe et un tiret accolé.
  @Test
  void persisterConcerts_sousSalleSousAbreviationDuComplexe_rattacheeAuComplexe() {
    final UUID rondPoint =
        jdbc.queryForObject(
            "INSERT INTO salles (salle_cle, nom, nom_norm, dept) VALUES ('theatre du rond point',"
                + " 'Théâtre du Rond-Point', 'theatre du rond point', '75') RETURNING id",
            Map.of(),
            UUID.class);
    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                ConcertBrut.nouveau()
                    .artiste("Artiste Tardieu")
                    .date(DATE_RECENTE)
                    .heure("19:00")
                    .salle("Th du Rond Point -Salle Jean Tardieu")
                    .ville("Paris")
                    .dept("75")
                    .url("https://eventim.example/tardieu")
                    .source("eventim")
                    .salleSourceId("eventim:internal:th du rond point salle jean tardieu")
                    .construire())));

    assertEquals(
        rondPoint,
        jdbc.queryForObject(
            "SELECT s.salle_parent_id FROM salles s JOIN evenements e ON e.salle_id = s.id"
                + " WHERE e.artiste_norm = 'artiste tardieu'",
            Map.of(),
            UUID.class));
  }

  // La Merise : Eventim ajoute la commune au nom, ce n'est pas une salle interne.
  @Test
  void persisterConcerts_nomTermineParLaCommune_rattacheALaSalleSansCreerDeSousSalle() {
    final UUID merise =
        jdbc.queryForObject(
            "INSERT INTO salles (salle_cle, nom, nom_norm, dept) VALUES ('la merise', 'La Merise',"
                + " 'la merise', '78') RETURNING id",
            Map.of(),
            UUID.class);
    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                ConcertBrut.nouveau()
                    .artiste("Artiste Merise")
                    .date(DATE_RECENTE)
                    .heure("20:00")
                    .salle("La Merise - Trappes")
                    .ville("Trappes")
                    .dept("78")
                    .url("https://eventim.example/merise")
                    .source("eventim")
                    .salleSourceId("eventim:internal:la merise trappes@78190")
                    .construire())));

    assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM salles", Map.of(), Long.class));
    assertEquals(
        merise,
        jdbc.queryForObject(
            "SELECT salle_id FROM evenements WHERE artiste_norm = 'artiste merise'",
            Map.of(),
            UUID.class));
  }

  /**
   * Un complexe multi-salles (La Seine Musicale) ne doit jamais mélanger deux halls
   * physiquement distincts sous un même salle_id — la seconde sous-salle qualifiée rencontrée
   * devient un enfant du complexe plutôt que d'être fusionnée ou de rester ambiguë.
   */
  @Test
  void persisterConcerts_sallesHomonymesDeDeuxDepartements_restentDistinctes() {
    jdbc.update(
        "INSERT INTO salles (salle_cle, nom, nom_norm, dept) VALUES"
            + " ('tm75', 'Theatre Municipal', 'theatre municipal', '75'),"
            + " ('tm69', 'Theatre Municipal', 'theatre municipal', '69')",
        Map.of());

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                seanceHomonyme("Artiste Un", "75", "Paris"),
                seanceHomonyme("Artiste Deux", "69", "Lyon"))));

    assertEquals(
        List.of("69", "75"),
        jdbc.queryForList(
            "SELECT s.dept FROM evenements e JOIN salles s ON s.id = e.salle_id ORDER BY s.dept",
            Map.of(),
            String.class));
  }

  private static ConcertBrut seanceHomonyme(
      final String artiste, final String dept, final String ville) {
    return ConcertBrut.nouveau()
        .artiste(artiste)
        .date(DATE_RECENTE)
        .heure("20:30")
        .salle("Theatre Municipal")
        .ville(ville)
        .dept(dept)
        .url("https://tm.example/" + dept)
        .source("ticketmaster")
        .classification("music")
        .genre("Pop")
        .statut("onsale")
        .construire();
  }

  @Test
  void persisterConcerts_complexeMultiSalles_creeUneSousSalleDistincteEnEnfant() {
    final ConcertBrut grandeSeine =
        ConcertBrut.nouveau()
            .artiste("Artiste Grande Seine")
            .date(DATE_RECENTE)
            .heure("20:30")
            .salle("La Seine Musicale - Grande Seine")
            .ville("Boulogne-Billancourt")
            .dept("92")
            .url("https://tm.example/grande-seine")
            .source("ticketmaster")
            .classification("music")
            .genre("Pop")
            .statut("onsale")
            .salleSourceId("ticketmaster:venue-grande-seine")
            .construire();
    persisterConcerts.persisterConcerts(seuls(List.of(grandeSeine)));

    final ConcertBrut auditorium =
        ConcertBrut.nouveau()
            .artiste("Artiste Auditorium")
            .date(DATE_RECENTE)
            .heure("20:30")
            .salle("La Seine Musicale - Auditorium P.devedjian")
            .ville("Boulogne-Billancourt")
            .dept("92")
            .url("https://tm.example/auditorium")
            .source("ticketmaster")
            .classification("music")
            .genre("Pop")
            .statut("onsale")
            .salleSourceId("ticketmaster:venue-auditorium")
            .construire();
    persisterConcerts.persisterConcerts(seuls(List.of(auditorium)));

    final List<Map<String, Object>> salles =
        jdbc.queryForList(
            "SELECT id::text, nom, salle_parent_id::text FROM salles ORDER BY nom", Map.of());
    assertEquals(2, salles.size(), "les deux halls doivent rester deux salles distinctes");

    final Map<String, Object> salleGrandeSeine =
        salles.stream()
            .filter(s -> ((String) s.get("nom")).contains("Grande Seine"))
            .findFirst()
            .orElseThrow();
    final Map<String, Object> salleAuditorium =
        salles.stream()
            .filter(s -> ((String) s.get("nom")).contains("Auditorium"))
            .findFirst()
            .orElseThrow();

    assertNull(
        salleGrandeSeine.get("salle_parent_id"), "la première salle rencontrée reste le parent");
    assertEquals(
        salleGrandeSeine.get("id"),
        salleAuditorium.get("salle_parent_id"),
        "la seconde sous-salle doit être rattachée à la première comme complexe");

    final List<String> sallesDistinctesParConcert =
        jdbc.queryForList("SELECT DISTINCT salle_id::text FROM concerts", Map.of(), String.class);
    assertEquals(
        2,
        sallesDistinctesParConcert.size(),
        "chaque concert doit rester rattaché à son propre hall, jamais confondu avec l'autre");
  }

  private static ConcertBrut concertDansDept(
      final String artiste,
      final String salle,
      final String ville,
      final String dept,
      final String salleSourceId) {
    return ConcertBrut.nouveau()
        .artiste(artiste)
        .date("2098-10-31")
        .heure("20:00")
        .salle(salle)
        .ville(ville)
        .dept(dept)
        .url("https://example.com/" + artiste.toLowerCase().replace(" ", "-") + "-" + dept)
        .source("ticketmaster")
        .classification("music")
        .genre("Pop")
        .statut("onsale")
        .salleSourceId(salleSourceId)
        .construire();
  }

  private UUID insererSalleDansDept(final String nom, final String dept) {
    return jdbc.queryForObject(
        "INSERT INTO salles (salle_cle, nom, nom_norm, dept) VALUES (:cle, :nom, :norm, :dept)"
            + " RETURNING id",
        new MapSqlParameterSource()
            .addValue("cle", Normalisation.normaliserTexte(nom))
            .addValue("nom", nom)
            .addValue("norm", Normalisation.normaliserTexte(nom))
            .addValue("dept", dept),
        UUID.class);
  }

  /**
   * Des dizaines de salles distinctes partagent un nom générique : un concert à Perpignan ne
   * doit jamais être rattaché au "Palais des Congres" homonyme de Vittel déjà en base, y compris
   * quand la clé naturelle (unique) de ce nom est déjà prise.
   */
  @Test
  void persisterConcerts_nomGeneriqueHomonymeAutreDept_creeUneSalleDistincte() {
    final UUID vittel = insererSalleDansDept("Palais des Congres", "88");
    when(clientNominatim.geocoder("Palais des Congres, Perpignan")).thenReturn(Optional.empty());

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                concertDansDept(
                    "Tina Arena",
                    "Palais des Congres",
                    "Perpignan",
                    "66",
                    "ticketmaster:venue-66"))));

    final Map<String, Object> salle =
        jdbc.queryForMap(
            "SELECT s.id, s.dept FROM concerts c JOIN salles s ON s.id = c.salle_id"
                + " WHERE c.artiste_norm = 'tina arena'",
            Map.of());
    assertNotEquals(vittel, salle.get("id"), "jamais la salle homonyme d'un autre département");
    assertEquals("66", salle.get("dept"));
  }

  // Un mapping salle_sources rejeté pour incohérence géographique était recontourné à chaque
  // cycle sans jamais être corrigé : il doit être réassigné à la salle cohérente trouvée.
  @Test
  void persisterConcerts_mappingSalleSourcesIncoherent_estReassigneALaSalleCoherente() {
    final UUID vittel = insererSalleDansDept("Palais des Congres", "88");
    jdbc.update(
        "INSERT INTO salle_sources (salle_id, source, identifiant_externe)"
            + " VALUES (CAST(:id AS uuid), 'ticketmaster', 'venue-perpignan')",
        Map.of("id", vittel.toString()));
    when(clientNominatim.geocoder("Palais des Congres, Perpignan")).thenReturn(Optional.empty());

    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                concertDansDept(
                    "Tina Arena",
                    "Palais des Congres",
                    "Perpignan",
                    "66",
                    "ticketmaster:venue-perpignan"))));

    final UUID salleMapping =
        jdbc.queryForObject(
            "SELECT salle_id FROM salle_sources WHERE identifiant_externe = 'venue-perpignan'",
            Map.of(),
            UUID.class);
    assertNotEquals(vittel, salleMapping, "le mapping incohérent doit être réassigné");
    final UUID salleConcert =
        jdbc.queryForObject(
            "SELECT salle_id FROM concerts WHERE artiste_norm = 'tina arena'",
            Map.of(),
            UUID.class);
    assertEquals(salleMapping, salleConcert);
  }

  // Produit Eventim sans séance réelle (billet à validité longue) daté d'un placeholder passé.
  @Test
  void persisterConcerts_dateDejaPassee_nEstPasIngere() {
    persisterConcerts.persisterConcerts(
        seuls(List.of(concert("Rex Studios", "2024-01-01", "Le Grand Rex", "eventim"))));

    assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM evenements", Map.of(), Long.class));
  }

  // --- position et identifiant qualifié des lieux ---

  private ConcertBrut concertEventimPositionne(
      final String salle, final String codePostal, final String dept) {
    final String nomNorm = Normalisation.normaliserTexte(salle);
    return ConcertBrut.nouveau()
        .artiste("Tina Arena")
        .date(DATE_RECENTE)
        .heure("20:00")
        .salle(salle)
        .dept(dept)
        .url("https://www.eventim.fr/event/tina-" + codePostal)
        .source("eventim")
        .salleSourceId("eventim:" + IdentifiantLieuEventim.calculer(nomNorm, codePostal))
        .position(new PositionLieu(42.70, 2.89, codePostal))
        .construire();
  }

  @Test
  void persisterConcerts_lieuPositionne_enregistreLaPositionSurLeMappingEtLaSalle() {
    persisterConcerts.persisterConcerts(
        seuls(List.of(concertEventimPositionne("Palais des Congres", "66000", "66"))));

    assertEquals(
        "66000",
        jdbc.queryForObject(
            "SELECT code_postal FROM salle_sources WHERE identifiant_externe ="
                + " 'internal:palais des congres@66000'",
            Map.of(),
            String.class));
    assertEquals(
        42.70,
        jdbc.queryForObject(
            "SELECT s.latitude FROM salles s JOIN salle_sources ss ON ss.salle_id = s.id"
                + " WHERE ss.identifiant_externe = 'internal:palais des congres@66000'",
            Map.of(),
            Double.class),
        1e-9);
  }

  @Test
  void persisterConcerts_identifiantHistoriqueMemeDepartement_rattacheEtQualifieLeMapping() {
    final UUID salle = creerSalleAvecMappingEventim("Palais des Congres", "66");

    persisterConcerts.persisterConcerts(
        seuls(List.of(concertEventimPositionne("Palais des Congres", "66000", "66"))));

    assertEquals(
        salle,
        jdbc.queryForObject(
            "SELECT salle_id FROM salle_sources WHERE identifiant_externe ="
                + " 'internal:palais des congres@66000'",
            Map.of(),
            UUID.class));
  }

  // Un homonyme d'un autre département ne récupère jamais la salle de l'identifiant historique.
  @Test
  void persisterConcerts_identifiantHistoriqueAutreDepartement_neRattachePas() {
    final UUID salleVittel = creerSalleAvecMappingEventim("Palais des Congres", "88");

    persisterConcerts.persisterConcerts(
        seuls(List.of(concertEventimPositionne("Palais des Congres", "66000", "66"))));

    final UUID salleConcert =
        jdbc.queryForObject(
            "SELECT salle_id FROM concerts WHERE artiste_norm = 'tina arena'",
            Map.of(),
            UUID.class);
    assertNotEquals(salleVittel, salleConcert);
  }

  private UUID creerSalleAvecMappingEventim(final String nom, final String dept) {
    final UUID id = UUID.randomUUID();
    final String nomNorm = Normalisation.normaliserTexte(nom);
    jdbc.update(
        "INSERT INTO salles (id, salle_cle, nom, nom_norm, dept)"
            + " VALUES (CAST(:id AS uuid), :cle, :nom, :nomNorm, :dept)",
        Map.of(
            "id",
            id.toString(),
            "cle",
            nomNorm + " " + dept,
            "nom",
            nom,
            "nomNorm",
            nomNorm,
            "dept",
            dept));
    jdbc.update(
        "INSERT INTO salle_sources (salle_id, source, identifiant_externe)"
            + " VALUES (CAST(:id AS uuid), 'eventim', :identifiant)",
        Map.of("id", id.toString(), "identifiant", "internal:" + nomNorm));
    return id;
  }

  // La première date reste publiée : la seconde est une autre séance, pas un report.
  @Test
  void persisterConcerts_secondeDateDUneManifestationEncorePubliee_neDeplacePasLaPremiere() {
    final ConcertBrut.Constructeur base =
        ConcertBrut.nouveau()
            .artiste("Izia")
            .heure("20:00")
            .salle("Olympia")
            .ville("Paris")
            .dept("75")
            .url("https://www.ticketmaster.fr/fr/manifestation/izia/idmanif/653099")
            .source("ticketmaster")
            .classification("music");
    final ConcertBrut premiere = base.date("2098-11-18").statut("onsale").construire();
    persisterConcerts.persisterConcerts(seuls(List.of(premiere)));
    final UUID initiale = jdbc.queryForObject("SELECT id FROM evenements", Map.of(), UUID.class);

    persisterConcerts.persisterConcerts(
        seuls(List.of(premiere, base.date("2099-11-18").statut("rescheduled").construire())));

    assertEquals(
        "2098-11-18",
        jdbc.queryForObject(
            "SELECT date::text FROM evenements WHERE id = CAST(:id AS uuid)",
            Map.of("id", initiale.toString()),
            String.class));
    assertEquals(2L, jdbc.queryForObject("SELECT COUNT(*) FROM evenements", Map.of(), Long.class));
  }

  // La fiche porte une offre VIP à côté de sa séance : une matinée reste une autre séance.
  @Test
  void persisterConcerts_ficheAvecOffrePackEtSeance_neAbsorbePasUneAutreSeance() {
    final ConcertBrut.Constructeur base =
        ConcertBrut.nouveau()
            .artiste("Izia")
            .date("2098-11-18")
            .salle("Olympia")
            .ville("Paris")
            .dept("75")
            .source("ticketmaster")
            .classification("music")
            .statut("onsale");
    jdbc.update(
        "INSERT INTO salles (salle_cle, nom, nom_norm, ville, dept)"
            + " VALUES ('olympia', 'Olympia', 'olympia', 'Paris', '75')",
        Map.of());
    persisterConcerts.persisterConcerts(
        seuls(
            List.of(base.heure("20:00").url("https://www.ticketmaster.fr/event/1").construire())));
    persisterConcerts.persisterConcerts(
        seuls(
            List.of(
                base.heure("20:00")
                    .url("https://www.ticketmaster.fr/fr/pack/izia/2")
                    .construire())));

    assertEquals(
        2L, jdbc.queryForObject("SELECT COUNT(*) FROM observations", Map.of(), Long.class));
    persisterConcerts.persisterConcerts(
        seuls(
            List.of(base.heure("14:00").url("https://www.ticketmaster.fr/event/3").construire())));

    assertEquals(
        0L,
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM evenements WHERE salle_id IS NULL", Map.of(), Long.class));
    assertEquals(
        List.of("14:00:00", "20:00:00"),
        jdbc.queryForList(
            "SELECT heure::text FROM evenements ORDER BY heure", Map.of(), String.class));
  }

  private static ConcertBrut sansSalle(final String ville, final String source) {
    return ConcertBrut.nouveau()
        .artiste("Sans Salle")
        .date("2098-11-12")
        .heure("20:00")
        .salle("")
        .ville(ville)
        .url("https://" + source + ".example/sans-salle")
        .source(source)
        .statut("onsale")
        .construire();
  }

  // Sans salle, la ville distingue : son écriture ou son absence ne crée pas de seconde fiche.
  @ParameterizedTest
  @CsvSource({"Saint Denis,Saint-Denis", "'',Saint-Denis", "Saint-Denis,''"})
  void persisterConcerts_villeSansSalleReecrite_gardeLaMemeFiche(
      final String avant, final String apres) {
    persisterConcerts.persisterConcerts(seuls(List.of(sansSalle(avant, "ticketmaster"))));
    persisterConcerts.persisterConcerts(seuls(List.of(sansSalle(apres, "eventim"))));

    assertEquals(1L, nombreEvenements());
  }

  // Une billetterie répète l'annulation, l'autre vend encore : l'administrateur a tranché.
  @Test
  void persisterConcerts_seanceMaintenueParLAdministrateur_resteEnVenteJusquAUneNouvelleAnnonce() {
    passer("ticketmaster", null);
    jdbc.update("UPDATE observations SET updated_at = now() - interval '5 days'", Map.of());
    passer("eventim", "cancelled");
    jdbc.update(
        "UPDATE evenements SET statut = 'onsale', maintenu_le = now() + interval '1 second'",
        Map.of());

    passer("eventim", "cancelled");
    assertEquals("onsale", statutFiche());

    jdbc.update("UPDATE evenements SET maintenu_le = now() - interval '1 day'", Map.of());
    passer("ticketmaster", "cancelled");
    assertEquals("cancelled", statutFiche());
  }
}
