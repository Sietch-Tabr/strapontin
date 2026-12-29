/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

/**
 * Partie de l'onglet « À traiter » demandée.
 * @since 3.2.9
 * @author Kwaite
 */
public enum VueSignalements {
  /** Signalements qui attendent une décision. */
  A_TRAITER,
  /** Signalements qui se referment seuls. */
  AUTOMATIQUES,
  /** Décisions des trente derniers jours, annulables. */
  TRAITES
}
