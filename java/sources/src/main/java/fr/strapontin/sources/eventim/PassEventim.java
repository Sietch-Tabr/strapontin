/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.eventim;

import java.time.LocalDate;
import java.util.Map;

/**
 * Reconnaissance d'un pass de plusieurs jours : début à minuit le premier
 * jour, fin un autre jour (une soirée a une heure de début).
 *
 * @since 3.2.3
 * @author Kwaite
 */
final class PassEventim {

  private static final int LONGUEUR_DATE = 10;
  private static final int HEURE_FIN_DE_NUIT_MAX = 12;

  private PassEventim() {}

  /**
   * @param liveEnt bloc {@code liveEntertainment} du produit
   * @param date jour de début (ISO)
   * @param heure heure de début, null si minuit
   * @return dernier jour du pass (ISO), null si le produit n'est pas un pass
   */
  /* package-private : appelé par MapeurProduitEventim (même package). */
  static String finDePass(
      final Map<String, Object> liveEnt, final String date, final String heure) {
    if (heure != null
        || !(liveEnt.get("endDate") instanceof String fin)
        || fin.length() < LONGUEUR_DATE) {
      return null;
    }
    final String jourFin = fin.substring(0, LONGUEUR_DATE);
    if (jourFin.compareTo(date) <= 0) {
      return null;
    }
    return finDeNuit(date, jourFin, fin) ? null : jourFin;
  }

  // Heure de fin lue dans « AAAA-MM-JJThh », 24 si l'API n'en donne pas de lisible.
  private static int heureDe(final String fin) {
    if (fin.length() < LONGUEUR_DATE + 3
        || !Character.isDigit(fin.charAt(11))
        || !Character.isDigit(fin.charAt(12))) {
      return 24;
    }
    return Integer.parseInt(fin.substring(11, 13));
  }

  // Un concert à minuit pile qui finit au petit matin n'est pas un pass.
  private static boolean finDeNuit(final String date, final String jourFin, final String fin) {
    final boolean lendemain = LocalDate.parse(date).plusDays(1).toString().equals(jourFin);
    final int heureFin = heureDe(fin);
    return lendemain && heureFin < HEURE_FIN_DE_NUIT_MAX;
  }
}
