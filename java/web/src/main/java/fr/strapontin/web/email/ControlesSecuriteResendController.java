/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.email;

import fr.strapontin.web.email.ControlesSecuriteResendService.ControleSecurite;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Contrôles de sécurité du compte Resend, réservés aux {@code ADMIN}.
 * @since 3.2.9
 * @author Kwaite
 */
@RestController
@RequestMapping("/api/admin/resend/controles-securite")
public class ControlesSecuriteResendController {

  private final ControlesSecuriteResendService service;

  /**
   * @param service lecture des contrôles
   */
  public ControlesSecuriteResendController(final ControlesSecuriteResendService service) {
    this.service = service;
  }

  /**
   * @return 200 avec les contrôles, 400 sans clé, 502 si Resend ne répond pas
   */
  @GetMapping
  public ResponseEntity<List<ControleSecurite>> lister() {
    return ResponseEntity.ok(service.lister());
  }

  /**
   * @param id identifiant du contrôle
   * @return 200 avec les éléments en cause
   */
  @GetMapping("/{id}/constats")
  public ResponseEntity<List<String>> listerConstats(@PathVariable final String id) {
    return ResponseEntity.ok(service.listerConstats(id));
  }

  /**
   * @return 200 si la demande est acceptée, 502 si Resend la refuse
   */
  @PostMapping("/relancer")
  public ResponseEntity<Map<String, Object>> relancer() {
    service.relancer();
    return ResponseEntity.ok(Map.of("succes", true));
  }
}
