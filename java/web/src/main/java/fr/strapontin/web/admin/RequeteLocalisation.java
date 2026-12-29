/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Position, commune et département retenus par l'administrateur ; un champ
 * absent n'est pas modifié.
 * @since 3.2.9
 * @author Kwaite
 */
public record RequeteLocalisation(
    @DecimalMin("-90") @DecimalMax("90") Double latitude,
    @DecimalMin("-180") @DecimalMax("180") Double longitude,
    @Size(max = 100, message = "Commune trop longue (100 caractères max).") String ville,
    @Pattern(regexp = "\\d{2}|2[AB]|97[1-6]|", message = "Département invalide.") String dept) {

  /** Un champ vide du formulaire vaut un champ absent. */
  public RequeteLocalisation {
    ville = renseigne(ville);
    dept = renseigne(dept);
  }

  private static String renseigne(final String saisie) {
    return saisie == null || saisie.isBlank() ? null : saisie.strip();
  }

  /**
   * @return {@code true} si la position est complète ou absente, et qu'une
   *     information au moins est donnée
   */
  @AssertTrue(message = "Renseigner une position complète, une commune ou un département.")
  public boolean isExploitable() {
    return (latitude == null) == (longitude == null)
        && (latitude != null || ville != null || dept != null);
  }
}
