/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import jakarta.validation.constraints.Size;

/**
 * Corps JSON de la requête POST /api/auth/forgot-username.
 *
 * @param email adresse du compte dont l'identifiant est oublié
 * @since 3.2.5
 * @author Kwaite
 */
public record IdentifiantOublieRequest(
    @Size(max = 254, message = "Adresse invalide.") String email) {}
