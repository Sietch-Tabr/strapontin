/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.core;

import java.util.Objects;

/**
 * Observation d'une billetterie absorbée par le concert d'une autre.
 * @param source billetterie qui publie le produit
 * @param url adresse du produit
 * @param statut statut de vente publié, peut être null
 * @since 3.2.3
 * @author Kwaite
 */
public record ObservationFusionnee(String source, String url, String statut) {

  /** Valide la présence de la source et de l'adresse. */
  public ObservationFusionnee {
    Objects.requireNonNull(source, "source");
    Objects.requireNonNull(url, "url");
  }
}
