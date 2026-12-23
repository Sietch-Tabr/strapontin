/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * Bornes des numéros de page demandés.
 *
 * @since 3.2.7
 * @author Kwaite
 */
class PaginationTest {

  @Test
  void numeroBorne_valeursHorsBornes_sontRamenees() {
    assertEquals(0, Pagination.numeroBorne(-3));
    assertEquals(Pagination.PAGE_MAX, Pagination.numeroBorne(Integer.MAX_VALUE));
    assertEquals(4, Pagination.numeroBorne(4));
  }
}
