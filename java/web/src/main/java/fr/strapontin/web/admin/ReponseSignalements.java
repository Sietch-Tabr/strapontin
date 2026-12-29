/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import java.util.List;

/**
 * Page de signalements de GET /api/admin/signalements, avec le catalogue des
 * types pour leur affichage en clair.
 * @param total nombre de signalements de la vue demandée
 * @param totaux nombre de signalements de chaque vue
 * @since 2.9.0
 * @author Kwaite
 */
public record ReponseSignalements(
    List<EntreeSignalement> signalements,
    int page,
    int totalPages,
    long total,
    Totaux totaux,
    List<CatalogueSignalements.TypeSignalement> catalogue) {

  /** Nombre de signalements de chaque vue. */
  public record Totaux(long aTraiter, long automatiques, long traites) {
    /* package-private : total d'une vue (même package). */
    long total(final VueSignalements vue) {
      return switch (vue) {
        case A_TRAITER -> aTraiter;
        case AUTOMATIQUES -> automatiques;
        case TRAITES -> traites;
      };
    }
  }
}
