/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;

/**
 * Corps JSON de la requête PATCH /api/admin/utilisateurs/{userId}.
 * @param motDePasse mot de passe de l'administrateur, exigé pour l'adresse ou la promotion
 * @param codeTotp code de double authentification de l'administrateur
 *
 * @since 2.1.0
 * @author Kwaite
 */
public record RequeteModifierUtilisateur(
    String nom,
    @Email(message = "Format d'email invalide.") String email,
    String role,
    @Size(max = 200) String motDePasse,
    @Size(max = 20) String codeTotp) {}
