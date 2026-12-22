/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import jakarta.validation.constraints.Size;

/**
 * Preuve d'identité de l'administrateur avant une action sur un compte.
 *
 * @param motDePasse mot de passe de l'administrateur connecté
 * @param codeTotp code de double authentification, ignoré si elle est inactive
 *
 * @since 3.2.7
 * @author Kwaite
 */
public record RequeteReauthentification(
    @Size(max = 200) String motDePasse, @Size(max = 20) String codeTotp) {}
