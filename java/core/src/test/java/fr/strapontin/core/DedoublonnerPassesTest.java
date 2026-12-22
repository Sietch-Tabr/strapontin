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
 * Passes de {@link Dedoublonner} (exacte, floue, repli sur la salle) et cas limites : quelles
 * séances sont reconnues pour une même.
 *
 * @since 3.2.4
 * @author Kwaite
 */
class DedoublonnerPassesTest {

  // --- Cas limites ---

  @Test
  void dedoublonner_listeVide_retourneListeVide() {
    assertEquals(List.of(), concertsGardes(List.of()));
  }

  @Test
  void dedoublonner_concertUnique_retourneUnElement() {
    final var concerts = List.of(concert("Radiohead", "2025-06-15", "Zénith Paris"));
    assertEquals(1, concertsGardes(concerts).size());
  }

  @Test
  void dedoublonner_concertUnique_conserveTousLesChamps() {
    final var c =
        ConcertBrut.nouveau()
            .artiste("Radiohead")
            .date("2025-06-15")
            .heure("20:00")
            .salle("Zénith Paris")
            .ville("Paris")
            .dept("75")
            .url("https://example.com")
            .source("ticketmaster")
            .classification("music")
            .genre("Rock")
            .construire();
    final var resultat = concertsGardes(List.of(c));
    assertEquals(1, resultat.size());
    final var r = resultat.get(0);
    assertEquals("Radiohead", r.artiste());
    assertEquals("2025-06-15", r.date());
    assertEquals("20:00", r.heure());
    assertEquals("Zénith Paris", r.salle());
    assertEquals("Paris", r.ville());
    assertEquals("75", r.dept());
    assertEquals("https://example.com", r.url());
    assertEquals("ticketmaster", r.source());
    assertEquals("music", r.classification());
    assertEquals("Rock", r.genre());
  }

  // --- Passe exacte ---

  @Test
  void dedoublonner_passeExacte_fusionneDeuxConcertsMemeDateVille() {
    final var concerts =
        List.of(
            concert("Beyoncé", "2025-07-10", "Stade de France", "Paris", "ticketmaster"),
            concert("Beyoncé", "2025-07-10", "Stade de France", "Paris", "eventim"));
    assertEquals(1, concertsGardes(concerts).size());
  }

  @Test
  void dedoublonner_passeExacte_neFusionnePasDeuxArtistesDistincts() {
    final var concerts =
        List.of(
            concert("Radiohead", "2025-06-15", "Zénith Paris", "Paris"),
            concert("Coldplay", "2025-06-15", "Accor Arena", "Paris"));
    assertEquals(2, concertsGardes(concerts).size());
  }

  @Test
  void dedoublonner_passeExacte_choisitPlusComplet() {
    final var complet =
        ConcertBrut.nouveau()
            .artiste("Daft Punk")
            .date("2025-08-20")
            .heure("21:00")
            .salle("Zénith Paris")
            .ville("Paris")
            .url("https://example.com")
            .source("eventim")
            .construire();
    final var incomplet =
        concert("Daft Punk", "2025-08-20", "Zénith Paris", "Paris", "ticketmaster");
    final var resultat = concertsGardes(List.of(incomplet, complet));
    assertEquals(1, resultat.size());
    assertEquals("https://example.com", resultat.get(0).url());
  }

  @Test
  void dedoublonner_passeExacte_prefereDiacritiquesACompleteEgale() {
    final var avecAccent = concert("Julien Doré", "2025-09-01", "Olympia", "Paris", "eventim");
    final var sansAccent = concert("Julien Dore", "2025-09-01", "Olympia", "Paris", "ticketmaster");
    final var resultat = concertsGardes(List.of(sansAccent, avecAccent));
    assertEquals(1, resultat.size());
    assertEquals("Julien Doré", resultat.get(0).artiste());
  }

  @Test
  void dedoublonner_completudeEgaleStatutConnuDuPerdantOrdreInitial_conserveStatut() {
    // Champs identiques hors statut/source : sans point dédié au statut, le
    // départage retient le premier élément, d'où le sans-statut placé en tête.
    final var sansStatut =
        ConcertBrut.nouveau()
            .artiste("Angele")
            .date("2026-11-06")
            .heure("20:30")
            .salle("Zenith")
            .ville("Paris")
            .dept("75")
            .url("https://example.com")
            .source("eventim")
            .classification("music")
            .genre("Pop")
            .construire();
    final var avecStatut =
        ConcertBrut.nouveau()
            .artiste("Angele")
            .date("2026-11-06")
            .heure("20:30")
            .salle("Zenith")
            .ville("Paris")
            .dept("75")
            .url("https://example.com")
            .source("ticketmaster")
            .classification("music")
            .genre("Pop")
            .statut("presale")
            .construire();

    final var resultat = concertsGardes(List.of(sansStatut, avecStatut));

    assertEquals(1, resultat.size());
    assertEquals("presale", resultat.get(0).statut());
  }

  // --- Passe fuzzy ---

  @Test
  void dedoublonner_passeFuzzy_fusionne2NomsSimilaires() {
    // "julien clerc" vs "julien clere" — distance 1, sim ~0.917
    final var concerts =
        List.of(
            concert("Julien Clerc", "2025-10-05", "Casino de Paris", "Paris", "ticketmaster"),
            concert("Julien Clere", "2025-10-05", "Casino de Paris", "Paris", "bandsintown"));
    assertEquals(1, concertsGardes(concerts).size());
  }

  @Test
  void dedoublonner_passeFuzzy_neFusionnePasBeatlesVsTheBeatles() {
    // "beatles" vs "the beatles" — distance 4, sim ≈ 0.636
    final var concerts =
        List.of(
            concert("The Beatles", "2025-11-01", "Olympia", "Paris", "ticketmaster"),
            concert("Beatles", "2025-11-01", "Olympia", "Paris", "eventim"));
    assertEquals(2, concertsGardes(concerts).size());
  }

  @Test
  void dedoublonner_passeFuzzy_neFusionnePasArtistesDistincts() {
    final var concerts =
        List.of(
            concert("Radiohead", "2025-11-12", "Accor Arena", "Paris", "ticketmaster"),
            concert("Coldplay", "2025-11-12", "Stade de France", "Paris", "eventim"));
    assertEquals(2, concertsGardes(concerts).size());
  }

  // --- Fallback salle ---

  @Test
  void dedoublonner_fallbackSalle_fusionneVillesDivergentes() {
    // Stade de France : TM donne Paris, Eventim donne Saint-Denis
    final var concerts =
        List.of(
            concert("Beyoncé", "2025-06-15", "Stade de France", "Paris", "ticketmaster"),
            concert("Beyoncé", "2025-06-15", "Stade de France", "Saint-Denis", "eventim"));
    assertEquals(1, concertsGardes(concerts).size());
  }

  @Test
  void dedoublonner_fallbackSalle_neFusionnePasArtistesDistincts() {
    final var concerts =
        List.of(
            concert("Radiohead", "2025-06-15", "Stade de France", "Paris", "ticketmaster"),
            concert("Coldplay", "2025-06-15", "Stade de France", "Saint-Denis", "eventim"));
    assertEquals(2, concertsGardes(concerts).size());
  }

  // --- Ville null ---

  @Test
  void dedoublonner_villeNull_fusionneMemeSalle() {
    // ville null des deux côtés, même salle → repli sur salle_norm comme clé → fusionné
    final var concerts =
        List.of(
            concert("Portishead", "2025-05-20", "La Cigale", null, "bandsintown"),
            concert("Portishead", "2025-05-20", "La Cigale", null, "ticketmaster"));
    assertEquals(1, concertsGardes(concerts).size());
  }

  @Test
  void dedoublonner_villeNull_neFusionnePasSallesDifferentes() {
    final var concerts =
        List.of(
            concert("Portishead", "2025-05-20", "La Cigale", null, "bandsintown"),
            concert("Portishead", "2025-05-21", "Olympia", null, "ticketmaster"));
    assertEquals(2, concertsGardes(concerts).size());
  }

  /**
   * deux concerts du même artiste, même date, même ville, mais aucune ville renseignée
   * (null) et deux salles réellement différentes ne doivent pas fusionner — avant le correctif,
   * la clé de la passe exacte utilisait "" pour toute ville absente, fusionnant à tort deux
   * concerts distincts faute de salle dans la clé.
   */
  @Test
  void dedoublonner_villeNullMemeDateSallesDifferentes_neFusionnePas() {
    final var concerts =
        List.of(
            concert("Portishead", "2025-05-20", "La Cigale", null, "bandsintown"),
            concert("Portishead", "2025-05-20", "Olympia", null, "ticketmaster"));
    assertEquals(2, concertsGardes(concerts).size());
  }

  // Une fiche sans heure ne doit pas faire le pont entre une matinée et une soirée.
  @Test
  void dedoublonner_ficheSansHeure_neReunitPasMatineeEtSoiree() {
    final ConcertBrut.Constructeur base =
        ConcertBrut.nouveau()
            .artiste("Radiohead")
            .date("2025-06-15")
            .salle("Zénith Paris")
            .ville("Paris")
            .dept("75");
    final var concerts =
        List.of(
            base.heure(null).source("eventim").url("https://a").construire(),
            base.heure("14:00").source("ticketmaster").url("https://b").construire(),
            base.heure("20:00").source("ticketmaster").url("https://c").construire());

    assertEquals(2, concertsGardes(concerts).size());
  }
}
