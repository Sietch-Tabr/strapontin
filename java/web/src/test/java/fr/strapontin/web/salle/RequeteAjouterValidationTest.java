/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.salle;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

/**
 * Forme des identifiants externes reçus à l'ajout d'une salle.
 *
 * @since 3.2.7
 * @author Kwaite
 */
class RequeteAjouterValidationTest {

  private final Validator validateur = Validation.buildDefaultValidatorFactory().getValidator();

  private boolean valide(final String tm, final String osm, final String dept) {
    return validateur.validate(new RequeteAjouter("Olympia", tm, osm, null, dept)).isEmpty();
  }

  @Test
  void identifiants_formesAttendues_sontAcceptes() {
    assertTrue(valide("KovZpZAEAd6A", "way/12345", "75"));
    assertTrue(valide(null, null, null));
    assertTrue(valide("", "", ""));
  }

  @Test
  void identifiants_formesLibres_sontRefuses() {
    assertFalse(valide("a,eventim:autre", null, null));
    assertFalse(valide(null, "n'importe quoi", null));
    assertFalse(valide(null, null, "Paris"));
  }
}
