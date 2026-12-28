/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import static fr.strapontin.web.ControllerUtils.erreur;

import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Corrections faites depuis un signalement : fiches, situation de la salle,
 * élément Wikidata. HTTP pur, réservé aux {@code ADMIN}.
 * @since 3.2.9
 * @author Kwaite
 */
@RestController
@RequestMapping("/api/admin/signalements/{id}")
public class TraitementSignalementsController {

  private final FichesSignaleesService fiches;
  private final LocalisationSalleService localisation;
  private final ElementWikidataService element;

  /**
   * @param fiches fiches d'un signalement
   * @param localisation position, commune et département d'une salle
   * @param element élément Wikidata d'une salle
   */
  public TraitementSignalementsController(
      final FichesSignaleesService fiches,
      final LocalisationSalleService localisation,
      final ElementWikidataService element) {
    this.fiches = fiches;
    this.localisation = localisation;
    this.element = element;
  }

  /**
   * @param id identifiant du signalement
   * @return 200 avec les fiches à comparer, 404 si le signalement n'en porte pas
   */
  @GetMapping("/fiches")
  public ResponseEntity<List<FicheSignalee>> listerFiches(@PathVariable final long id) {
    return ResponseEntity.of(fiches.lister(id));
  }

  /**
   * @param id identifiant du signalement
   * @param requete décision et fiches choisies
   * @return 200 si appliquée, 404 si le signalement ou une fiche n'y est plus
   */
  @PostMapping("/fiches")
  public ResponseEntity<Map<String, Object>> decider(
      @PathVariable final long id, @Valid @RequestBody final RequeteDecisionFiches requete) {
    return repondre(fiches.decider(id, requete));
  }

  /**
   * @param id identifiant du signalement
   * @return 200 si la salle est déclarée à plusieurs scènes, 404 sinon
   */
  @PostMapping("/plusieurs-scenes")
  public ResponseEntity<Map<String, Object>> declarerPlusieursScenes(@PathVariable final long id) {
    return repondre(fiches.declarerPlusieursScenes(id));
  }

  /**
   * @param id identifiant du signalement
   * @return 200 avec la situation connue et les adresses trouvées, 404 sinon
   */
  @GetMapping("/localisation")
  public ResponseEntity<PropositionLocalisation> proposer(@PathVariable final long id) {
    return ResponseEntity.of(localisation.proposer(id));
  }

  /**
   * @param id identifiant du signalement
   * @param requete situation retenue
   * @return 200 si enregistrée, 400 si elle est incohérente, 404 sinon
   */
  @PostMapping("/localisation")
  public ResponseEntity<Map<String, Object>> localiser(
      @PathVariable final long id, @Valid @RequestBody final RequeteLocalisation requete) {
    return repondre(localisation.enregistrer(id, requete));
  }

  /**
   * @param id identifiant du signalement
   * @return 200 si l'élément est confirmé, 404 sinon
   */
  @PostMapping("/element-wikidata/confirmer")
  public ResponseEntity<Map<String, Object>> confirmerElement(@PathVariable final long id) {
    return repondre(element.confirmer(id));
  }

  /**
   * @param id identifiant du signalement
   * @return 200 si l'élément est écarté, 404 sinon
   */
  @PostMapping("/element-wikidata/ecarter")
  public ResponseEntity<Map<String, Object>> ecarterElement(@PathVariable final long id) {
    return repondre(element.ecarter(id));
  }

  /**
   * @param id identifiant du signalement
   * @return 200 si la position est alignée sur l'élément, 404 sinon
   */
  @PostMapping("/element-wikidata/aligner")
  public ResponseEntity<Map<String, Object>> alignerPosition(@PathVariable final long id) {
    return repondre(element.aligner(id));
  }

  private static ResponseEntity<Map<String, Object>> repondre(final boolean applique) {
    return applique
        ? ResponseEntity.ok(Map.of("succes", true))
        : erreur(404, "Signalement inconnu, déjà traité, ou données changées entre-temps.");
  }
}
