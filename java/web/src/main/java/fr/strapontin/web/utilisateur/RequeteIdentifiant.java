/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.utilisateur;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Corps JSON de la requête PATCH /api/user/identifiant.
 *
 * @since 2.1.0
 * @author Kwaite
 */
public record RequeteIdentifiant(
    @NotBlank(message = "L'identifiant est obligatoire.") String identifiant,
    @NotBlank(message = "Le mot de passe est obligatoire.")
        @Size(max = 200, message = "Mot de passe trop long.")
        String motDePasse,
    @Size(max = 20, message = "Code trop long.") String codeTotp) {}
