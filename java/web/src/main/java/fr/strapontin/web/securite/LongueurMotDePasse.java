/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.nio.charset.StandardCharsets;

/**
 * Limite de bcrypt : un mot de passe de plus de 72 octets en UTF-8 est refusé.
 *
 * @since 3.2.7
 * @author Kwaite
 */
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = LongueurMotDePasse.Validateur.class)
public @interface LongueurMotDePasse {

  /** Plafond de bcrypt, en octets. */
  int OCTETS_MAX = 72;

  /**
   * @return message affiché à l'utilisateur
   */
  String message() default
      "Mot de passe trop long (72 octets au plus, une lettre accentuée en compte deux).";

  /**
   * @return groupes de validation
   */
  Class<?>[] groups() default {};

  /**
   * @return charge utile de Bean Validation
   */
  Class<? extends Payload>[] payload() default {};

  /** Mesure la saisie en octets. */
  class Validateur implements ConstraintValidator<LongueurMotDePasse, String> {

    @Override
    public boolean isValid(final String valeur, final ConstraintValidatorContext contexte) {
      return valeur == null || valeur.getBytes(StandardCharsets.UTF_8).length <= OCTETS_MAX;
    }
  }
}
