/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.email;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/**
 * Dates des alertes d'administration : toujours en date et heure de Paris,
 * lisibles, jamais l'horodatage brut d'un script ou d'un instant UTC.
 * @since 3.2.3
 * @author Kwaite
 */
final class DatesAlerte {

  /* package-private : comparée par les alertes (même package). */
  static final String INCONNUE = "date inconnue";

  private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
  private static final DateTimeFormatter LISIBLE =
      DateTimeFormatter.ofPattern("d MMMM yyyy 'à' HH 'h' mm", Locale.FRENCH);
  private static final DateTimeFormatter HORODATAGE_BACKUP =
      DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

  private DatesAlerte() {}

  /**
   * @param horodatage horodatage {@code AAAAMMJJ_HHMMSS} du script de backup,
   *     déjà en heure de Paris (fuseau du serveur)
   * @return la date lisible, ou {@link #INCONNUE} si la valeur est absente ou
   *     invalide
   */
  /* package-private : appelé par les alertes (même package). */
  static String depuisHorodatageBackup(final String horodatage) {
    if (horodatage == null || horodatage.isBlank()) {
      return INCONNUE;
    }
    try {
      return LISIBLE.format(LocalDateTime.parse(horodatage.strip(), HORODATAGE_BACKUP));
    } catch (DateTimeParseException e) {
      return INCONNUE;
    }
  }

  /**
   * @param instantIso instant ISO-8601 (UTC)
   * @return la date lisible à Paris, ou {@link #INCONNUE} si la valeur est
   *     absente ou invalide
   */
  /* package-private : appelé par les alertes (même package). */
  static String depuisInstantIso(final String instantIso) {
    if (instantIso == null || instantIso.isBlank()) {
      return INCONNUE;
    }
    try {
      return LISIBLE.format(Instant.parse(instantIso.strip()).atZone(PARIS));
    } catch (DateTimeParseException e) {
      return INCONNUE;
    }
  }
}
