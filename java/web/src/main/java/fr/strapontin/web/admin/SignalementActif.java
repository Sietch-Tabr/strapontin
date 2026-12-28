/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import java.util.Map;
import java.util.UUID;

/**
 * Signalement non résolu, tel que lu avant d'appliquer une décision.
 * @param entiteType {@code salle}, {@code artiste}, {@code evenement}…
 * @param entiteId entité concernée
 * @param details détails JSON, vides s'il n'y en a pas
 * @since 3.2.9
 * @author Kwaite
 */
record SignalementActif(
    long id, String type, String entiteType, UUID entiteId, Map<String, Object> details) {

  /* package-private : lecture d'un détail textuel (même package). */
  String detail(final String cle) {
    final Object valeur = details.get(cle);
    return valeur == null ? null : valeur.toString();
  }
}
