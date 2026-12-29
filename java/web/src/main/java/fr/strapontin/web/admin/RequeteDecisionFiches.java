/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/**
 * Décision prise sur une ou plusieurs fiches d'un signalement.
 * @param decision ce qu'il advient des fiches
 * @param fiches fiches concernées, parmi celles du signalement
 * @since 3.2.9
 * @author Kwaite
 */
public record RequeteDecisionFiches(
    @NotNull Decision decision, @NotEmpty @Size(max = 200) List<@NotNull UUID> fiches) {

  /** Décision applicable à une fiche. */
  public enum Decision {
    /** La séance n'a pas lieu : montrée comme annulée. */
    ANNULER,
    /** Fiche en double ou erronée : masquée. */
    ECARTER,
    /** La séance a bien lieu. */
    MAINTENIR
  }
}
