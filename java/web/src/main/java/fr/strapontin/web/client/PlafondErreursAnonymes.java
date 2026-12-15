/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.client;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import fr.strapontin.web.admin.LogAdminService;
import fr.strapontin.web.securite.LimiteurDebit;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;

/**
 * Plafond horaire commun à tous les signalements d'erreur sans session : une
 * adresse change à volonté, aucune limite par adresse ne suffit.
 *
 * @since 3.2.5
 * @author Kwaite
 */
final class PlafondErreursAnonymes {

  /* package-private : lu par ClientControllerTest (même package). */
  static final int MAX_PAR_HEURE = 60;
  private static final String CLE = "anonymes";
  private static final Duration FENETRE = Duration.ofHours(1);

  private final LogAdminService logAdminService;
  private final LimiteurDebit limiteur =
      new LimiteurDebit(MAX_PAR_HEURE, FENETRE, FENETRE.plusMinutes(1), 10);
  // Une seule trace par heure du plafond atteint.
  private final Cache<String, Boolean> signale =
      Caffeine.newBuilder().expireAfterWrite(FENETRE).maximumSize(1).build();

  /**
   * @param logAdminService journalisation du plafond atteint
   */
  /* package-private : instancié par ClientController (même package). */
  PlafondErreursAnonymes(final LogAdminService logAdminService) {
    this.logAdminService = Objects.requireNonNull(logAdminService);
  }

  /**
   * Compte une erreur sans session et dit si le plafond horaire est dépassé ; le
   * dépassement est consigné une fois par heure.
   *
   * @return vrai si l'erreur doit être refusée
   */
  /* package-private : appelé par ClientController (même package). */
  boolean atteint() {
    if (limiteur.autoriser(CLE)) {
      return false;
    }
    if (signale.asMap().putIfAbsent(CLE, true) == null) {
      logAdminService.logAdmin(
          "warn",
          "client-js",
          "Plafond horaire des erreurs client sans session atteint : les suivantes sont perdues",
          Map.of("plafondParHeure", MAX_PAR_HEURE));
    }
    return true;
  }
}
