/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Motif donné pour écarter un signalement sans corriger la donnée.
 * @param motif raison, en clair
 * @since 3.2.9
 * @author Kwaite
 */
public record RequeteMotif(@NotBlank @Size(max = 300) String motif) {}
