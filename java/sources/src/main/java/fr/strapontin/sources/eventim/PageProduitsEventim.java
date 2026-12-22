/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.eventim;

import fr.strapontin.core.ConcertBrut;
import java.util.List;

/**
 * Page de produits Eventim — {@code succes} distingue une page réellement
 * vide d'un appel HTTP qui n'a jamais abouti ; {@code totalPages} borne la
 * pagination, {@code nbProduits} compte les produits reçus avant mapping,
 * {@code lieux} liste tous les lieux de la requête, au-delà de la page reçue.
 * @since 3.0.1
 * @author Kwaite
 */
record PageProduitsEventim(
    List<ConcertBrut> concerts,
    int total,
    int totalPages,
    int nbProduits,
    boolean succes,
    List<String> lieux) {

  /* package-private : page légitimement vide (0 résultat, pas d'échec HTTP). */
  static final PageProduitsEventim VIDE =
      new PageProduitsEventim(List.of(), 0, 0, 0, true, List.of());

  /* package-private : appel HTTP en échec. */
  static final PageProduitsEventim ECHEC =
      new PageProduitsEventim(List.of(), 0, 0, 0, false, List.of());

  /* package-private : utilisé par EventimLieuxFetcher (même package).
   * Se fonde sur les produits reçus, pas sur les concerts retenus : une page
   * de visites de musée n'est pas la dernière. */
  boolean estVide() {
    return nbProduits == 0;
  }
}
