/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.salle;

import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Remise à zéro de la limite des signalements, appelée par le global-setup E2E
 * en profil {@code dev}.
 * <p>{@code @Profile} porte sur la classe : posé sur une méthode de contrôleur,
 * il ne retire pas la route.
 * @since 3.2.7
 * @author Kwaite
 */
@Profile("dev")
@RestController
@RequestMapping("/api/salles")
public class SalleDevController {

  private final SalleController salles;

  /**
   * @param salles porte l'état à remettre à zéro
   */
  public SalleDevController(final SalleController salles) {
    this.salles = salles;
  }

  /**
   * @return 204
   */
  @DeleteMapping("/rate-limits/signalement")
  public ResponseEntity<Void> reinitialiserBucketsSignalement() {
    salles.reinitialiserLimiteSignalement();
    return ResponseEntity.noContent().build();
  }
}
