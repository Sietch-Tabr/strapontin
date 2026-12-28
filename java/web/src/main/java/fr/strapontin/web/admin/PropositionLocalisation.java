/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import java.util.List;

/**
 * Ce que l'on sait de la situation d'une salle, et les adresses trouvées pour
 * elle.
 * @param actuelle situation enregistrée
 * @param propositions lieux trouvés, du plus pertinent au moins pertinent
 * @since 3.2.9
 * @author Kwaite
 */
public record PropositionLocalisation(Situation actuelle, List<Situation> propositions) {

  /** Copie la liste : l'appelant garde la sienne. */
  public PropositionLocalisation {
    propositions = List.copyOf(propositions);
  }

  /** Lieu, avec sa position, sa commune et son département s'ils sont connus. */
  public record Situation(
      String nom, Double latitude, Double longitude, String ville, String dept) {}
}
