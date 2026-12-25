/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.salle;

import static fr.strapontin.web.ControllerUtils.erreur;

import fr.strapontin.web.BudgetRecherchesExternes;
import fr.strapontin.web.ErreurMetier;
import fr.strapontin.web.email.EmailService;
import fr.strapontin.web.securite.LimiteurDebit;
import fr.strapontin.web.securite.UtilisateurDetails;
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
 * Contrôleur REST pour la gestion des salles suivies — HTTP pur, délègue
 * toute la logique métier et l'accès aux données à {@link SalleService}.
 *
 * @since 2.0.0
 * @author Kwaite
 */
@RestController
@RequestMapping("/api/salles")
public class SalleController {

  private static final int MAX_SIGNALEMENTS_PAR_HEURE = 3;
  private static final int LONGUEUR_MIN_RECHERCHE = 2;
  private static final int MAX_AJOUTS_PAR_HEURE = 100;

  private final SalleService salleService;
  private final ConfirmationLieu confirmationLieu;
  private final EmailService emailService;
  private final BudgetRecherchesExternes budgetRecherches;

  // Chaque ajout déclenche une collecte auprès des billetteries.
  private final LimiteurDebit limiteurAjouts =
      new LimiteurDebit(
          MAX_AJOUTS_PAR_HEURE, Duration.ofHours(1), Duration.ofHours(1).plusMinutes(1), 10_000);

  private final LimiteurDebit limiteurSignalement =
      new LimiteurDebit(
          MAX_SIGNALEMENTS_PAR_HEURE,
          Duration.ofHours(1),
          Duration.ofHours(1).plusMinutes(1),
          10_000);

  /**
   * @param salleService service de gestion des salles
   * @param emailService service d'envoi d'emails
   * @param budgetRecherches plafonds des recherches qui interrogent un service
   *     externe
   * @param confirmationLieu contrôle des identifiants de lieu reçus
   */
  public SalleController(
      final SalleService salleService,
      final EmailService emailService,
      final BudgetRecherchesExternes budgetRecherches,
      final ConfirmationLieu confirmationLieu) {
    this.confirmationLieu = confirmationLieu;
    this.salleService = salleService;
    this.emailService = emailService;
    this.budgetRecherches = budgetRecherches;
  }

  /**
   * Liste les salles suivies, avec suggestions si {@code q} est fourni ; 429
   * si l'utilisateur enchaîne trop de recherches.
   * @param recherche terme de recherche (optionnel, min 2 caractères)
   * @param auth contexte d'authentification
   * @return la liste des salles et les suggestions
   */
  @GetMapping
  public ResponseEntity<ReponseSalles> listerSalles(
      @RequestParam(name = "q", required = false, defaultValue = "") final String recherche,
      final Authentication auth) {
    final String userId = utilisateur(auth).id();
    if (recherche.strip().length() >= LONGUEUR_MIN_RECHERCHE
        && !budgetRecherches.autoriserUtilisateur(userId)) {
      throw new ErreurMetier("Trop de recherches. Patientez quelques secondes.", 429);
    }
    final ReponseSalles reponse = salleService.lister(userId, recherche);
    confirmationLieu.retenir(reponse.resultats());
    return ResponseEntity.ok(reponse);
  }

  /**
   * Ajoute une salle à la liste de suivi.
   *
   * @param requete corps JSON avec le nom et l'ID TM optionnel
   * @param auth contexte d'authentification
   * @return 201 si créée — 409 si doublon, 400 si invalide/cap (via
   *     {@link GlobalExceptionHandler} )
   */
  @PostMapping
  public ResponseEntity<Map<String, Object>> ajouterSalle(
      @Valid @RequestBody final RequeteAjouter requete, final Authentication auth) {
    final String userId = utilisateur(auth).id();
    final String nom = requete.nom() == null ? "" : requete.nom().strip();
    if (nom.isEmpty() || nom.length() > 200) {
      return ResponseEntity.badRequest().body(Map.of("erreur", "Identifiant de salle invalide."));
    }
    if (!limiteurAjouts.autoriser(userId)) {
      throw new ErreurMetier("Trop d'ajouts en peu de temps. Réessayez plus tard.", 429);
    }
    final String tmVenueId = confirmationLieu.lieuTicketmaster(videVersNull(requete.tmVenueId()));
    final String osmId = confirmationLieu.lieuOsm(videVersNull(requete.osmId()));
    final String wikidataId = confirmationLieu.lieuWikidata(videVersNull(requete.wikidataId()));

    salleService.ajouter(
        new SalleService.DonneesAjoutSalle(
            userId, nom, tmVenueId, osmId, wikidataId, videVersNull(requete.dept())));
    return ResponseEntity.status(201).body(Map.of("succes", true));
  }

  private static String videVersNull(final String valeur) {
    return valeur == null || valeur.isBlank() ? null : valeur.strip();
  }

  /**
   * Supprime une salle de la liste de suivi.
   *
   * @param salleId UUID stable de la salle
   * @param auth contexte d'authentification
   * @return 204 si supprimée
   */
  @DeleteMapping("/{salleId}")
  public ResponseEntity<Void> supprimerSalle(
      @PathVariable final UUID salleId, final Authentication auth) {
    final String userId = utilisateur(auth).id();
    salleService.supprimer(userId, salleId);
    return ResponseEntity.noContent().build();
  }

  /**
   * Signale une salle absente (email admin + confirmation), rate-limité.
   * @param requete corps JSON avec nom, ville, urlSite, commentaire
   * @param auth contexte d'authentification
   * @return 204 si transmis, 400 si invalide, 429 si rate limit atteint
   */
  @PostMapping("/signaler")
  public ResponseEntity<Map<String, Object>> signalerManquante(
      @Valid @RequestBody final RequeteSignalementSalle requete, final Authentication auth) {
    final UtilisateurDetails utilisateur = utilisateur(auth);

    // @Valid rejette une requête invalide avant cette méthode : le
    // rate-limiting ci-dessous n'est donc jamais consommé par elle.
    final String nom = requete.nom().strip();
    final String ville = requete.ville() == null ? "" : requete.ville().strip();
    final String urlSite = requete.urlSite() == null ? "" : requete.urlSite().strip();
    final String commentaire = requete.commentaire() == null ? "" : requete.commentaire().strip();

    if (!limiteurSignalement.autoriser(utilisateur.id())) {
      return erreur(429, "Trop de signalements. Réessayez dans une heure.");
    }

    if (emailService.quotaEpuise()) {
      return erreur(503, EmailService.MESSAGE_ENVOI_INDISPONIBLE);
    }
    final boolean envoye =
        emailService.envoyerSignalementSalleManquante(
            new EmailService.SignalementSalleManquante(
                nom, ville, urlSite, commentaire, utilisateur.email()));
    if (!envoye) {
      return erreur(503, EmailService.MESSAGE_ENVOI_INDISPONIBLE);
    }
    return ResponseEntity.noContent().build();
  }

  /* package-private : appelé par SalleDevController. */
  void reinitialiserLimiteSignalement() {
    limiteurSignalement.reinitialiser();
  }

  private static UtilisateurDetails utilisateur(final Authentication auth) {
    return (UtilisateurDetails) auth.getPrincipal();
  }
}
