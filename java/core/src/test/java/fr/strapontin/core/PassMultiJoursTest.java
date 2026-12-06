/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Un pass n'est écarté que si un billet d'un jour de la période couvre le même artiste. */
class PassMultiJoursTest {

  private static ConcertBrut billet(final String artiste, final String date, final String salle) {
    return ConcertBrut.nouveau()
        .artiste(artiste)
        .date(date)
        .salle(salle)
        .ville("Paris")
        .source("eventim")
        .construire();
  }

  private static ConcertBrut pass(
      final String artiste, final String debut, final String fin, final String salle) {
    return billet(artiste, debut, salle).copier().finDePass(fin).construire();
  }

  @Test
  void sansPassRedondants_billetDUnJourDansLaPeriode_ecartePass() {
    final ConcertBrut jour = billet("Kyo", "2098-05-16", "Parc");

    final List<ConcertBrut> resultat =
        PassMultiJours.sansPassRedondants(
            List.of(pass("Kyo", "2098-05-15", "2098-05-16", "Parc"), jour));

    assertEquals(List.of(jour), resultat);
  }

  @Test
  void sansPassRedondants_aucunBilletDUnJour_gardeLePass() {
    final ConcertBrut pass = pass("Vianney", "2098-06-24", "2098-06-26", "Parc");

    assertEquals(List.of(pass), PassMultiJours.sansPassRedondants(List.of(pass)));
  }

  @Test
  void sansPassRedondants_billetHorsDeLaPeriode_gardeLePass() {
    final ConcertBrut pass = pass("Kyo", "2098-05-15", "2098-05-16", "Parc");
    final ConcertBrut autreJour = billet("Kyo", "2098-05-30", "Parc");

    assertEquals(
        List.of(pass, autreJour), PassMultiJours.sansPassRedondants(List.of(pass, autreJour)));
  }

  @Test
  void sansPassRedondants_billetDUnAutreArtisteOuUneAutreSalle_gardeLePass() {
    final ConcertBrut pass = pass("Kyo", "2098-05-15", "2098-05-16", "Parc");
    final ConcertBrut autreArtiste = billet("Bardix", "2098-05-16", "Parc");
    final ConcertBrut autreSalle = billet("Kyo", "2098-05-16", "Zenith");

    assertEquals(
        List.of(pass, autreArtiste, autreSalle),
        PassMultiJours.sansPassRedondants(List.of(pass, autreArtiste, autreSalle)));
  }

  @Test
  void dedoublonner_passEtBilletDUnJour_neGardeQueLeBillet() {
    final List<ConcertFusionne> resultat =
        Dedoublonner.dedoublonner(
            List.of(
                pass("Kyo", "2098-05-15", "2098-05-16", "Parc"),
                billet("Kyo", "2098-05-16", "Parc")));

    assertEquals(1, resultat.size());
    assertEquals("2098-05-16", resultat.get(0).concert().date());
  }
}
