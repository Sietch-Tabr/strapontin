/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.core;

import static fr.strapontin.core.ConcertsDeTest.concert;
import static fr.strapontin.core.ConcertsDeTest.concertsGardes;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Fusion de séances reconnues par {@link Dedoublonner} : observations conservées, salle et nom
 * retenus, tolérance sur l'heure.
 *
 * @since 3.2.4
 * @author Kwaite
 */
class DedoublonnerFusionTest {

  @Test
  void dedoublonner_deuxBilletteriesMemeSeance_gardeLObservationDeLAutre() {
    final var tm =
        ConcertBrut.nouveau()
            .artiste("Radiohead")
            .date("2027-06-15")
            .salle("Zénith Paris")
            .ville("Paris")
            .url("https://tm/1")
            .source("ticketmaster")
            .statut("onsale")
            .construire();
    final var eventim =
        ConcertBrut.nouveau()
            .artiste("Radiohead")
            .date("2027-06-15")
            .salle("Zénith Paris")
            .ville("Paris")
            .url("https://eventim/22")
            .source("eventim")
            .construire();

    final var resultat = Dedoublonner.dedoublonner(List.of(tm, eventim));

    assertEquals(1, resultat.size());
    assertEquals("ticketmaster", resultat.get(0).concert().source());
    assertEquals(
        List.of(new ObservationFusionnee("eventim", "https://eventim/22", null)),
        resultat.get(0).observationsAbsorbees());
  }

  @Test
  void dedoublonner_deuxBilletteriesPlateauxDifferents_reunitLesInvites() {
    final var tm =
        ConcertBrut.nouveau()
            .artiste("Vitaa")
            .date("2027-06-15")
            .salle("Le Dôme")
            .ville("Marseille")
            .url("https://tm/1")
            .source("ticketmaster")
            .construire();
    final var eventim =
        ConcertBrut.nouveau()
            .artiste("Vitaa")
            .date("2027-06-15")
            .salle("Le Dôme")
            .ville("Marseille")
            .url("https://eventim/22")
            .source("eventim")
            .artistesInvites(List.of("Slimane", "Vitaa"))
            .construire();

    final var resultat = concertsGardes(List.of(tm, eventim));

    assertEquals(List.of("Slimane"), resultat.get(0).artistesInvites());
  }

  @Test
  void dedoublonner_memeObservation_neLaRetientPasCommeAbsorbee() {
    final var premier =
        ConcertBrut.nouveau()
            .artiste("Radiohead")
            .date("2027-06-15")
            .salle("Zénith Paris")
            .ville("Paris")
            .url("https://tm/1")
            .source("ticketmaster")
            .construire();

    final var resultat = Dedoublonner.dedoublonner(List.of(premier, premier));

    assertEquals(List.of(), resultat.get(0).observationsAbsorbees());
  }

  // Trois publications réparties sur deux passes (exacte puis floue) : les deux observations
  // perdantes sont gardées, celle de la première passe n'est pas perdue à la seconde.
  @Test
  void dedoublonner_troisBilletteriesSurDeuxPasses_gardeLesDeuxObservationsAbsorbees() {
    final var tm =
        ConcertBrut.nouveau()
            .artiste("Radiohead")
            .date("2027-06-15")
            .heure("20:00")
            .salle("Zénith Paris")
            .ville("Paris")
            .url("https://tm/1")
            .source("ticketmaster")
            .construire();
    final var eventim =
        ConcertBrut.nouveau()
            .artiste("Radiohead")
            .date("2027-06-15")
            .heure("20:00")
            .salle("Zénith Paris")
            .ville("Paris")
            .url("https://eventim/22")
            .source("eventim")
            .construire();
    final var site =
        ConcertBrut.nouveau()
            .artiste("Radiohead")
            .date("2027-06-15")
            .heure("20:00")
            .salle("Zénith de Paris")
            .ville("Paris")
            .url("https://site/3")
            .source("site_salle")
            .construire();

    final var resultat = Dedoublonner.dedoublonner(List.of(tm, eventim, site));

    assertEquals(1, resultat.size());
    assertEquals(
        List.of("https://eventim/22", "https://site/3"),
        resultat.get(0).observationsAbsorbees().stream()
            .map(ObservationFusionnee::url)
            .sorted()
            .toList());
  }

  // --- Sélection de salle dans fusionner ---

  @Test
  void dedoublonner_passeExacte_prefereSalleAvecDiacritiques() {
    final var avecAccent = concert("Mika", "2025-10-01", "Zénith Paris", "Paris", "eventim");
    final var sansAccent = concert("Mika", "2025-10-01", "ZENITH PARIS", "Paris", "ticketmaster");
    final var resultat = concertsGardes(List.of(sansAccent, avecAccent));
    assertEquals(1, resultat.size());
    assertEquals("Zénith Paris", resultat.get(0).salle());
  }

  @Test
  void dedoublonner_passeExacte_prefereSalleAvecCasseMixte() {
    final var casseMixte = concert("Stromae", "2025-11-05", "Accor Arena", "Paris", "eventim");
    final var toutMajuscules =
        concert("Stromae", "2025-11-05", "ACCOR ARENA", "Paris", "ticketmaster");
    final var resultat = concertsGardes(List.of(toutMajuscules, casseMixte));
    assertEquals(1, resultat.size());
    assertEquals("Accor Arena", resultat.get(0).salle());
  }

  // Le nom retenu pour l'affichage peut venir d'Eventim ; le nom publié reste celui de la source
  // du concert gardé (Ticketmaster), sans quoi la salle serait renommée en alternance.
  @Test
  void dedoublonner_nomRetenuDUneAutreSource_gardeLeNomPublieParLaSourceDuConcert() {
    final var tm =
        ConcertBrut.nouveau()
            .artiste("Mika")
            .date("2025-10-01")
            .salle("Carre des Docks - le Havre Normandie")
            .ville("Le Havre")
            .statut("onsale")
            .source("ticketmaster")
            .construire();
    final var eventim =
        concert("Mika", "2025-10-01", "Carré des Docks Le Havre", "Le Havre", "eventim");

    final var resultat = concertsGardes(List.of(tm, eventim));

    assertEquals(1, resultat.size());
    assertEquals("ticketmaster", resultat.get(0).source());
    assertEquals("Carré des Docks Le Havre", resultat.get(0).salle());
    assertEquals("Carre des Docks - le Havre Normandie", resultat.get(0).sallePubliee());
  }

  // --- Heure ---

  @Test
  void dedoublonner_matineeEtSoiree_neFusionnePasHeuresDifferentes() {
    final var matinee =
        ConcertBrut.nouveau()
            .artiste("Comédie Musicale")
            .date("2025-06-15")
            .heure("15:00")
            .salle("Zénith Paris")
            .ville("Paris")
            .source("ticketmaster")
            .construire();
    final var soiree =
        ConcertBrut.nouveau()
            .artiste("Comédie Musicale")
            .date("2025-06-15")
            .heure("20:00")
            .salle("Zénith Paris")
            .ville("Paris")
            .source("eventim")
            .construire();
    assertEquals(2, concertsGardes(List.of(matinee, soiree)).size());
  }

  // non-régression : deux fiches TM du même évènement réel (types "package"/"prestation")
  // décalées d'1 minute exacte doivent fusionner malgré l'écart d'heure.
  @Test
  void dedoublonner_heuresEcartUneMinute_fusionneMalgreEcart() {
    final var prestation =
        ConcertBrut.nouveau()
            .artiste("Baby Keem")
            .date("2026-09-03")
            .heure("20:31")
            .salle("L'Olympia")
            .ville("Paris")
            .source("ticketmaster")
            .construire();
    final var pack =
        ConcertBrut.nouveau()
            .artiste("Baby Keem")
            .date("2026-09-03")
            .heure("20:30")
            .salle("L'Olympia")
            .ville("Paris")
            .source("ticketmaster")
            .construire();
    assertEquals(1, concertsGardes(List.of(prestation, pack)).size());
  }

  @Test
  void dedoublonner_heuresEcartAuDelaDeLaTolerance_neFusionnePas() {
    final var vingtHeures =
        ConcertBrut.nouveau()
            .artiste("Comédie Musicale")
            .date("2025-06-15")
            .heure("20:00")
            .salle("Zénith Paris")
            .ville("Paris")
            .source("ticketmaster")
            .construire();
    final var vingtHeuresDix =
        ConcertBrut.nouveau()
            .artiste("Comédie Musicale")
            .date("2025-06-15")
            .heure("20:10")
            .salle("Zénith Paris")
            .ville("Paris")
            .source("eventim")
            .construire();
    assertEquals(2, concertsGardes(List.of(vingtHeures, vingtHeuresDix)).size());
  }

  @Test
  void dedoublonner_heureAbsenteDunCote_fusionneMalgreTout() {
    final var sansHeure =
        ConcertBrut.nouveau()
            .artiste("Comédie Musicale")
            .date("2025-06-15")
            .salle("Zénith Paris")
            .ville("Paris")
            .source("ticketmaster")
            .construire();
    final var avecHeure =
        ConcertBrut.nouveau()
            .artiste("Comédie Musicale")
            .date("2025-06-15")
            .heure("20:00")
            .salle("Zénith Paris")
            .ville("Paris")
            .source("eventim")
            .construire();
    assertEquals(1, concertsGardes(List.of(sansHeure, avecHeure)).size());
  }
}
