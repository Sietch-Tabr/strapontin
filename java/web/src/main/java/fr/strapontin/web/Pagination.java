/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web;

/**
 * Bornes des listes paginées.
 *
 * @since 3.2.7
 * @author Kwaite
 */
public final class Pagination {

  /** Dernière page acceptée : au-delà, le décalage SQL déborderait. */
  public static final int PAGE_MAX = 100_000;

  private Pagination() {}

  /**
   * @param page numéro de page demandé
   * @return ce numéro ramené entre 0 et {@link #PAGE_MAX}
   */
  public static int numeroBorne(final int page) {
    return Math.clamp(page, 0, PAGE_MAX);
  }
}
