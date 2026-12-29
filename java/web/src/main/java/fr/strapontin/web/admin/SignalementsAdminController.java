/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import static fr.strapontin.web.ControllerUtils.erreur;
import static fr.strapontin.web.ControllerUtils.parseUuid;

import jakarta.validation.Valid;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Onglet admin « À traiter » : liste des signalements, mise à l'écart avec un
 * motif, retour sur une décision. HTTP pur, réservé aux {@code ADMIN}.
 * @since 2.9.0
 * @author Kwaite
 */
@RestController
@RequestMapping("/api/admin/signalements")
public class SignalementsAdminController {

  private static final String CLE_SUCCES = "succes";

  private final SignalementsAdminService service;
  private final SignalementsEtablisService etablis;

  /**
   * @param service lecture et décisions sur les signalements
   * @param etablis décisions portées par une salle ou un artiste
   */
  public SignalementsAdminController(
      final SignalementsAdminService service, final SignalementsEtablisService etablis) {
    this.service = service;
    this.etablis = etablis;
  }

  /**
   * @param vue partie demandée : à traiter (défaut), automatiques ou traités
   * @param page numéro de page (0-indexé, défaut 0)
   * @return 200 avec la page de résultats
   */
  @GetMapping
  public ResponseEntity<ReponseSignalements> lister(
      @RequestParam(defaultValue = "A_TRAITER") final VueSignalements vue,
      @RequestParam(defaultValue = "0") final int page) {
    return ResponseEntity.ok(service.lister(vue, page));
  }

  /**
   * @param id identifiant du signalement
   * @param requete motif, obligatoire
   * @return 200 si écarté, 404 si inconnu, déjà traité ou refermé seul
   */
  @PostMapping("/{id}/ecarter")
  public ResponseEntity<Map<String, Object>> ecarter(
      @PathVariable final long id, @Valid @RequestBody final RequeteMotif requete) {
    return service.ecarter(id, requete.motif())
        ? ResponseEntity.ok(Map.of(CLE_SUCCES, true))
        : erreur(404, "Signalement inconnu ou déjà traité.");
  }

  /**
   * @param id identifiant du signalement traité
   * @return 200 si la décision est annulée, 404 si aucune décision
   */
  @PostMapping("/{id}/annuler-decision")
  public ResponseEntity<Map<String, Object>> annulerDecision(@PathVariable final long id) {
    return service.annulerDecision(id)
        ? ResponseEntity.ok(Map.of(CLE_SUCCES, true))
        : erreur(404, "Aucune décision à annuler sur ce signalement.");
  }

  /**
   * @param salleId UUID de la salle signalée contaminée
   * @return 200 si levée, 400 si UUID invalide, 404 si aucun signalement actif
   */
  @PostMapping("/contamination/{salleId}/accepter")
  public ResponseEntity<Map<String, Object>> accepterContamination(
      @PathVariable final String salleId) {
    return decider(
        salleId, etablis::accepterContamination, "Aucune contamination signalée pour cette salle.");
  }

  /**
   * @param salleId UUID de la salle portant le doublon signalé
   * @return 200 si levé, 400 si UUID invalide, 404 si aucun signalement actif
   */
  @PostMapping("/doublon/{salleId}/distinctes")
  public ResponseEntity<Map<String, Object>> declarerSallesDistinctes(
      @PathVariable final String salleId) {
    return decider(
        salleId, etablis::declarerSallesDistinctes, "Aucun doublon signalé pour cette salle.");
  }

  /**
   * @param artisteId UUID de l'artiste dont le nom publié est accepté
   * @return 200 si levé, 400 si UUID invalide, 404 si aucun signalement actif
   */
  @PostMapping("/intervention/{artisteId}/accepter")
  public ResponseEntity<Map<String, Object>> accepterNomPublie(
      @PathVariable final String artisteId) {
    return decider(artisteId, etablis::accepterNomPublie, "Aucun nom à vérifier pour cet artiste.");
  }

  private static ResponseEntity<Map<String, Object>> decider(
      final String identifiant, final Predicate<UUID> decision, final String absent) {
    final UUID uuid = parseUuid(identifiant);
    if (uuid == null) {
      return erreur(400, "Identifiant invalide.");
    }
    return decision.test(uuid) ? ResponseEntity.ok(Map.of(CLE_SUCCES, true)) : erreur(404, absent);
  }
}
