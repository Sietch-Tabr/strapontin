/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.artiste;

import static fr.strapontin.web.ControllerUtils.utilisateur;

import fr.strapontin.web.BudgetRecherchesExternes;
import fr.strapontin.web.ErreurMetier;
import fr.strapontin.web.securite.LimiteurDebit;
import jakarta.validation.Valid;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Contrôleur REST pour la gestion des artistes suivis — HTTP pur, délègue
 * toute la logique métier et l'accès aux données à {@link ArtisteService}.
 * @since 2.0.0
 * @author Kwaite
 */
@RestController
@RequestMapping("/api/artistes")
public class ArtisteController {

  private static final int LONGUEUR_MIN_RECHERCHE = 2;
  private static final int MAX_AJOUTS_PAR_HEURE = 100;

  private final ArtisteService artisteService;
  private final BudgetRecherchesExternes budgetRecherches;

  // Chaque ajout déclenche une collecte : en boucle,
  // elle épuiserait le quota partagé.
  private final LimiteurDebit limiteurAjouts =
      new LimiteurDebit(
          MAX_AJOUTS_PAR_HEURE, Duration.ofHours(1), Duration.ofHours(1).plusMinutes(1), 10_000);

  /**
   * @param artisteService service de gestion des artistes
   * @param budgetRecherches plafonds des recherches qui interrogent un service
   *     externe
   */
  public ArtisteController(
      final ArtisteService artisteService, final BudgetRecherchesExternes budgetRecherches) {
    this.artisteService = artisteService;
    this.budgetRecherches = budgetRecherches;
  }

  /**
   * Liste les artistes suivis, avec suggestions si {@code q} est fourni ;
   * 429 si l'utilisateur enchaîne trop de recherches.
   * @param recherche terme de recherche (optionnel, min 2 caractères)
   * @param auth contexte d'authentification Spring Security
   * @return la liste des artistes et les suggestions
   */
  @GetMapping
  public ResponseEntity<ReponseArtistes> listerArtistes(
      @RequestParam(name = "q", required = false, defaultValue = "") final String recherche,
      final Authentication auth) {
    final String userId = utilisateur(auth).id();
    if (recherche.strip().length() >= LONGUEUR_MIN_RECHERCHE
        && !budgetRecherches.autoriserUtilisateur(userId)) {
      throw new ErreurMetier("Trop de recherches. Patientez quelques secondes.", 429);
    }
    return ResponseEntity.ok(artisteService.lister(userId, recherche));
  }

  /**
   * Ajoute un artiste à la liste de suivi de l'utilisateur.
   *
   * @param requete corps JSON avec le nom de l'artiste
   * @param auth contexte d'authentification
   * @return 201 si créé — 409 si doublon, 400 si cap atteint (via
   *     {@link GlobalExceptionHandler} )
   */
  @PostMapping
  public ResponseEntity<Map<String, Object>> ajouterArtiste(
      @Valid @RequestBody final RequeteAjouter requete, final Authentication auth) {
    final String userId = utilisateur(auth).id();
    if (!limiteurAjouts.autoriser(userId)) {
      throw new ErreurMetier("Trop d'ajouts en peu de temps. Réessayez plus tard.", 429);
    }
    artisteService.ajouter(userId, requete.nom().strip(), requete.wikidataId());
    return ResponseEntity.status(201).body(Map.of("succes", true));
  }

  /**
   * Supprime un artiste de la liste de suivi.
   *
   * @param artisteId UUID stable de l'artiste à supprimer
   * @param auth contexte d'authentification
   * @return 204 si supprimé
   */
  @DeleteMapping("/{artisteId}")
  public ResponseEntity<Void> supprimerArtiste(
      @PathVariable final UUID artisteId, final Authentication auth) {
    final String userId = utilisateur(auth).id();
    artisteService.supprimer(userId, artisteId);
    return ResponseEntity.noContent().build();
  }
}
