/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.utilisateur;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Corps de la suppression du compte : le secret du titulaire est exigé.
 *
 * @param motDePasse mot de passe actuel
 * @param codeTotp code de double authentification, requis s'il est activé
 * @since 3.2.3
 * @author Kwaite
 */
public record RequeteSuppressionCompte(
    @NotBlank(message = "Le mot de passe est obligatoire.")
        @Size(max = 200, message = "Mot de passe trop long.")
        String motDePasse,
    @Size(max = 20, message = "Code trop long.") String codeTotp) {}
