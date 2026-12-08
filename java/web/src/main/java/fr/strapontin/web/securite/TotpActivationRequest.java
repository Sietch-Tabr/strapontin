/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Corps de {@code POST /api/totp/confirmer} : premier code et mot de passe.
 *
 * @param code code à 6 chiffres de l'application
 * @param motDePasse mot de passe actuel du compte
 * @since 3.2.4
 * @author Kwaite
 */
public record TotpActivationRequest(
    @NotBlank(message = "Le code TOTP est requis.") @Size(max = 20, message = "Code invalide.")
        String code,
    @NotBlank(message = "Le mot de passe est requis.")
        @Size(max = 200, message = "Mot de passe invalide.")
        String motDePasse) {}
