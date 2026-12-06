/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Corps JSON de la requête POST /api/auth/login.
 *
 * @since 2.1.0
 * @author Kwaite
 */
public record LoginRequest(
    @NotBlank(message = "L'identifiant est requis.")
        @Size(max = 100, message = "Identifiant ou mot de passe incorrect.")
        String identifiant,
    @NotBlank(message = "Le mot de passe est requis.")
        @Size(max = 200, message = "Identifiant ou mot de passe incorrect.")
        String motDePasse) {}
