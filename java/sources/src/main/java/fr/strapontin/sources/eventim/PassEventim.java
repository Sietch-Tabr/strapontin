/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.eventim;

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
    return jourFin.compareTo(date) > 0 ? jourFin : null;
  }
}
