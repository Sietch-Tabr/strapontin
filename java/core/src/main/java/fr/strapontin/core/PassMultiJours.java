/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.core;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Objects;

/**
 * Écarte la fiche d'un pass de plusieurs jours quand le lot contient un billet
 * d'un jour du même artiste dans la même salle, pendant la période du pass.
 *
 * @since 3.2.3
 * @author Kwaite
 */
final class PassMultiJours {

  private PassMultiJours() {}

  /**
   * @param concerts concerts du lot, pass compris
   * @return les concerts sans les pass dont un billet d'un jour couvre l'artiste
   */
  /* package-private : appelé par Dedoublonner (même package). */
  static List<ConcertBrut> sansPassRedondants(final List<ConcertBrut> concerts) {
    Objects.requireNonNull(concerts, "concerts");
    return concerts.stream().filter(c -> !estRedondant(c, concerts)).toList();
  }

  private static boolean estRedondant(final ConcertBrut pass, final List<ConcertBrut> concerts) {
    if (!pass.dateAConfirmer()) {
      return false;
    }
    final String artiste = Normalisation.normaliserTexte(pass.artiste());
    final String salle = Normalisation.normaliserTexte(pass.salle());
    return concerts.stream()
        .filter(autre -> !autre.dateAConfirmer())
        .filter(autre -> Normalisation.normaliserTexte(autre.artiste()).equals(artiste))
        .filter(autre -> Normalisation.normaliserTexte(autre.salle()).equals(salle))
        .anyMatch(autre -> dansLaPeriode(autre.date(), pass.date(), pass.finDePass()));
  }

  private static boolean dansLaPeriode(final String date, final String debut, final String fin) {
    try {
      final LocalDate jour = LocalDate.parse(date);
      return !jour.isBefore(LocalDate.parse(debut)) && !jour.isAfter(LocalDate.parse(fin));
    } catch (DateTimeParseException _) {
      return false;
    }
  }
}
