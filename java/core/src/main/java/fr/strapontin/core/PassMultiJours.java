/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.core;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
    // Dates des billets d'un jour, par artiste et salle normalisés, calculées une fois.
    final Map<String, List<String>> joursParLieu = new HashMap<>();
    for (final ConcertBrut concert : concerts) {
      if (!concert.dateAConfirmer()) {
        joursParLieu.computeIfAbsent(cle(concert), k -> new ArrayList<>()).add(concert.date());
      }
    }
    return concerts.stream().filter(c -> !estRedondant(c, joursParLieu)).toList();
  }

  private static String cle(final ConcertBrut concert) {
    return Normalisation.normaliserTexte(concert.artiste())
        + "|"
        + Normalisation.normaliserTexte(concert.salle());
  }

  private static boolean estRedondant(
      final ConcertBrut pass, final Map<String, List<String>> joursParLieu) {
    if (!pass.dateAConfirmer()) {
      return false;
    }
    return joursParLieu.getOrDefault(cle(pass), List.of()).stream()
        .anyMatch(jour -> dansLaPeriode(jour, pass.date(), pass.finDePass()));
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
