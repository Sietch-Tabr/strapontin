/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.utilisateur;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/**
 * Tests unitaires de validation Bean Validation de {@link RequeteEmailChange}.
 *
 * @since 2.7.11
 * @author Kwaite
 */
class RequeteEmailChangeValidationTest {

  private static final ValidatorFactory FABRIQUE = Validation.buildDefaultValidatorFactory();
  private static final Validator VALIDATOR = FABRIQUE.getValidator();

  @AfterAll
  static void fermerFabrique() {
    FABRIQUE.close();
  }

  @Test
  void email_formatValide_estValide() {
    final Set<ConstraintViolation<RequeteEmailChange>> violations =
        VALIDATOR.validate(new RequeteEmailChange("bob@test.fr", "mdp", null));
    assertTrue(violations.isEmpty());
  }

  @Test
  void email_null_estRejete() {
    final Set<ConstraintViolation<RequeteEmailChange>> violations =
        VALIDATOR.validate(new RequeteEmailChange(null, "mdp", null));
    assertEquals(Set.of(NotBlank.class), contraintes(violations));
  }

  @Test
  void email_formatInvalide_estRejete() {
    final Set<ConstraintViolation<RequeteEmailChange>> violations =
        VALIDATOR.validate(new RequeteEmailChange("pas-un-email", "mdp", null));
    assertEquals(Set.of(Email.class), contraintes(violations));
  }

  @Test
  void email_tropLong_estRejeteParLaContrainteDeTaille() {
    // Valide pour @Email (partie locale de 64, étiquettes de 63) mais de 259 caractères.
    final String domaine = ("b".repeat(63) + ".").repeat(3) + "fr";
    final Set<ConstraintViolation<RequeteEmailChange>> violations =
        VALIDATOR.validate(new RequeteEmailChange("a".repeat(64) + "@" + domaine, "mdp", null));
    assertEquals(
        Set.of(Size.class),
        violations.stream()
            .map(v -> v.getConstraintDescriptor().getAnnotation().annotationType())
            .collect(Collectors.toSet()));
  }

  @Test
  void motDePasse_absent_estRejete() {
    final Set<ConstraintViolation<RequeteEmailChange>> violations =
        VALIDATOR.validate(new RequeteEmailChange("bob@test.fr", " ", null));
    assertEquals(Set.of(NotBlank.class), contraintes(violations));
  }

  private static Set<Class<?>> contraintes(
      final Set<ConstraintViolation<RequeteEmailChange>> violations) {
    return violations.stream()
        .map(v -> (Class<?>) v.getConstraintDescriptor().getAnnotation().annotationType())
        .collect(Collectors.toSet());
  }
}
