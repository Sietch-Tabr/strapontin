/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.salle;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Corps JSON de la requête POST /api/salles — {@code nom} obligatoire,
 * {@code tmVenueId}/{@code osmId}/{@code wikidataId} optionnels ;
 * {@code wikidataId} est concaténé dans une requête SPARQL par
 * {@code WikidataSalleSource}, d'où son format contraint.
 * @since 2.1.0
 * @author Kwaite
 */
public record RequeteAjouter(
    @NotBlank(message = "Le nom de la salle est obligatoire.")
        @Size(max = 200, message = "Nom trop long (200 caractères max).")
        String nom,
    @Pattern(regexp = "^[A-Za-z0-9_-]{0,64}$", message = "Identifiant de lieu invalide.")
        String tmVenueId,
    @Pattern(
            regexp = "^((node|way|relation)/[0-9]{1,20})?$",
            message = "Identifiant OpenStreetMap invalide.")
        String osmId,
    @Pattern(regexp = "^(Q[0-9]+)?$", message = "Format de Q-ID Wikidata invalide.")
        String wikidataId,
    @Pattern(regexp = "^([0-9]{2,3}|2[AB])?$", message = "Département invalide.") String dept) {

  /**
   * Construit une requête sans métadonnées OSM/Wikidata ni département.
   *
   * @param nom nom de la salle
   * @param tmVenueId identifiant Ticketmaster optionnel
   */
  public RequeteAjouter(final String nom, final String tmVenueId) {
    this(nom, tmVenueId, null, null, null);
  }
}
