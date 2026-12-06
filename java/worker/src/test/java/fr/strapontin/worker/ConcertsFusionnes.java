/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker;

import fr.strapontin.core.ConcertBrut;
import fr.strapontin.core.ConcertFusionne;
import java.util.List;

/**
 * Concerts qu'aucun doublon n'a absorbés, pour les tests qui alimentent la persistance sans
 * passer par le dédoublonnage.
 *
 * @since 3.2.3
 * @author Kwaite
 */
public final class ConcertsFusionnes {

  private ConcertsFusionnes() {}

  /**
   * @param concerts concerts bruts
   * @return les mêmes concerts, sans observation absorbée
   */
  public static List<ConcertFusionne> seuls(final List<ConcertBrut> concerts) {
    return concerts.stream().map(ConcertFusionne::seul).toList();
  }
}
