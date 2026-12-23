/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

/**
 * bcrypt refuse plus de 72 octets : la saisie est arrêtée à la validation.
 *
 * @since 3.2.7
 * @author Kwaite
 */
class LongueurMotDePasseTest {

  private final Validator validateur = Validation.buildDefaultValidatorFactory().getValidator();

  @Test
  void motDePasse_plusDe72Octets_estRefuseALaValidation() {
    assertFalse(
        validateur.validate(new ResetPasswordRequest("jeton", "é".repeat(37), null)).isEmpty());
    assertTrue(
        validateur.validate(new ResetPasswordRequest("jeton", "é".repeat(36), null)).isEmpty());
  }
}
