/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.core;

import java.util.List;

/**
 * Fabriques de concerts et lecture du résultat, partagées par les tests de {@link Dedoublonner}.
 *
 * @since 3.2.4
 * @author Kwaite
 */
final class ConcertsDeTest {

  private ConcertsDeTest() {}

  static ConcertBrut concert(final String artiste, final String date, final String salle) {
    return ConcertBrut.nouveau()
        .artiste(artiste)
        .date(date)
        .salle(salle)
        .source("ticketmaster")
        .construire();
  }

  static ConcertBrut concert(
      final String artiste, final String date, final String salle, final String ville) {
    return ConcertBrut.nouveau()
        .artiste(artiste)
        .date(date)
        .salle(salle)
        .ville(ville)
        .source("ticketmaster")
        .construire();
  }

  static ConcertBrut concert(
      final String artiste,
      final String date,
      final String salle,
      final String ville,
      final String source) {
    return ConcertBrut.nouveau()
        .artiste(artiste)
        .date(date)
        .salle(salle)
        .ville(ville)
        .source(source)
        .construire();
  }

  static List<ConcertBrut> concertsGardes(final List<ConcertBrut> concerts) {
    return Dedoublonner.dedoublonner(concerts).stream().map(ConcertFusionne::concert).toList();
  }
}
