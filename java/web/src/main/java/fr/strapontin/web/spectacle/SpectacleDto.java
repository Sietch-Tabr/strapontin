/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.spectacle;

import fr.strapontin.web.utils.Dates;
import java.time.Instant;

/**
 * Concert de la vue spectacles d'un utilisateur, pour affichage seul :
 * {@code informationNonConfirmee} signale des absences répétées, {@code
 * dateAConfirmer} la date du premier jour d'un pass.
 * @since 2.1.0
 * @author Kwaite
 */
public record SpectacleDto(
    String id,
    String artiste,
    String date,
    String heure,
    String salle,
    String ville,
    String url,
    String classification,
    Instant firstSeen,
    String statut,
    boolean estNew,
    Instant presaleDebut,
    String presaleNom,
    boolean informationNonConfirmee,
    boolean dateAConfirmer) {

  /**
   * @return date formatée (ex. "sam. 12 avr.")
   */
  public String dateFormatee() {
    return Dates.formater(date, false);
  }

  /**
   * @return date et heure formatées
   */
  public String dateHeureFormatee() {
    return Dates.formaterAvecHeure(date, heure);
  }

  /**
   * @return {@code true} si la prévente est encore à venir
   */
  public boolean presaleActive() {
    return presaleDebut != null && presaleDebut.isAfter(Instant.now());
  }
}
