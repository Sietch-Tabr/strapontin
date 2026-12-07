/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import jakarta.validation.constraints.NotNull;

/**
 * Corps de {@code PATCH /api/admin/salles/{uuid}/plusieurs-scenes}.
 *
 * @param plusieursScenes {@code true} si la salle regroupe plusieurs scènes
 * @since 3.2.3
 * @author Kwaite
 */
public record RequetePlusieursScenes(
    @NotNull(message = "Valeur manquante.") Boolean plusieursScenes) {}
