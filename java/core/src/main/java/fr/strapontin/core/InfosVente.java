/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.core;

/**
 * Statut de vente publié par une source ({@code onsale}, {@code presale}…),
 * prévente éventuelle (début ISO 8601, nom) et, pour un pass de plusieurs
 * jours, dernier jour couvert (date ISO) ; chaque champ peut être null.
 * @since 3.0.2
 * @author Kwaite
 */
public record InfosVente(String statut, String presaleDebut, String presaleNom, String finDePass) {

  /** Aucune information de vente. */
  public static final InfosVente INCONNUE = new InfosVente(null, null, null, null);
}
