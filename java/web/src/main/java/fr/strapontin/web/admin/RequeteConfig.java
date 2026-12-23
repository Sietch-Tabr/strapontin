/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Corps JSON de PATCH /api/admin/config ; le mot de passe et le code TOTP sont
 * exigés pour les clés qui mènent à un compte.
 *
 * @since 2.1.0
 * @author Kwaite
 */
public record RequeteConfig(
    @NotBlank(message = "Clé de configuration invalide.") String cle,
    String valeur,
    @Size(max = 200) String motDePasse,
    @Size(max = 20) String codeTotp) {}
