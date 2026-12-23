/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.invitation;

import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Remise à zéro de la cadence des invitations, appelée par le global-setup E2E
 * en profil {@code dev}.
 * <p>{@code @Profile} porte sur la classe : posé sur une méthode de contrôleur,
 * il ne retire pas la route.
 * @since 3.2.7
 * @author Kwaite
 */
@Profile("dev")
@RestController
@RequestMapping("/api/admin")
public class InvitationDevController {

  private final InvitationAdminService service;

  /**
   * @param service porte l'état à remettre à zéro
   */
  public InvitationDevController(final InvitationAdminService service) {
    this.service = service;
  }

  /**
   * @return 204
   */
  @DeleteMapping("/invitations/envois")
  public ResponseEntity<Void> reinitialiserEnvois() {
    service.reinitialiserEnvois();
    return ResponseEntity.noContent().build();
  }
}
