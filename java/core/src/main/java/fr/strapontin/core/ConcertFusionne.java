/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.core;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Concert gardé du dédoublonnage, avec les observations qu'il a absorbées.
 *
 * @param concert concert gardé
 * @param observationsAbsorbees observations des autres billetteries
 * @since 3.2.3
 * @author Kwaite
 */
public record ConcertFusionne(
    ConcertBrut concert, List<ObservationFusionnee> observationsAbsorbees) {

  /** Valide la présence du concert ; sans observation absorbée, liste vide. */
  public ConcertFusionne {
    Objects.requireNonNull(concert, "concert");
    observationsAbsorbees =
        observationsAbsorbees != null ? List.copyOf(observationsAbsorbees) : List.of();
  }

  /**
   * @param concert concert qu'aucun doublon n'a absorbé
   * @return le concert, sans observation absorbée
   */
  public static ConcertFusionne seul(final ConcertBrut concert) {
    return new ConcertFusionne(concert, List.of());
  }

  /**
   * @param autre concert écarté au profit de celui-ci
   * @return ce concert, avec en plus les observations que l'autre avait absorbées
   */
  public ConcertFusionne avecObservationsDe(final ConcertFusionne autre) {
    Objects.requireNonNull(autre, "autre");
    final Set<ObservationFusionnee> reunies = new LinkedHashSet<>(observationsAbsorbees);
    reunies.addAll(autre.observationsAbsorbees());
    return new ConcertFusionne(concert, List.copyOf(reunies));
  }
}
