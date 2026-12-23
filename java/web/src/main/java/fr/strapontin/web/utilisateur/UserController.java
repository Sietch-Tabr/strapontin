/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.utilisateur;

import static fr.strapontin.web.ControllerUtils.erreur;

import fr.strapontin.core.ReglesCommunes;
import fr.strapontin.web.admin.LogAdminService;
import fr.strapontin.web.securite.EssaisMotDePasse;
import fr.strapontin.web.securite.RegleIdentifiant;
import fr.strapontin.web.securite.SessionsCompte;
import fr.strapontin.web.securite.UtilisateurDetails;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Contrôleur REST pour le profil utilisateur courant — HTTP
 * pur, délègue à {@link UtilisateurRepository}. Modification
 * d'email volontairement absente (voir
 * {@link ParametresRestController}, flux à confirmation).
 * @since 2.0.0
 * @author Kwaite
 */
@RestController
@RequestMapping("/api/user")
public class UserController {

  /* package-private : lu par les tests (même package). */
  static final int MAX_ECHECS_MOT_DE_PASSE = EssaisMotDePasse.MAX_ECHECS;

  private final UtilisateurRepository utilisateurRepository;
  private final PasswordEncoder passwordEncoder;
  private final FindByIndexNameSessionRepository<? extends Session> sessionRepository;
  private final LogAdminService logAdminService;
  private final SessionsCompte sessionsCompte;
  private final ReauthentificationCompte reauthentification;
  // Budget unique : une session volée n'a pas un budget par action.
  private final EssaisMotDePasse echecsMotDePasseActuel;

  /**
   * @param utilisateurRepository accès aux données utilisateur
   * @param passwordEncoder encodeur bcrypt
   * @param sessionRepository sessions JDBC (révocation multi-appareils)
   * @param logAdminService journalisation du blocage après échecs répétés
   * @param sessionsCompte sessions du compte (suppression à la fermeture du compte)
   * @param reauthentification mot de passe et code avant une action sensible
   */
  public UserController(
      final UtilisateurRepository utilisateurRepository,
      final PasswordEncoder passwordEncoder,
      final FindByIndexNameSessionRepository<? extends Session> sessionRepository,
      final LogAdminService logAdminService,
      final SessionsCompte sessionsCompte,
      final ReauthentificationCompte reauthentification,
      final EssaisMotDePasse echecsMotDePasseActuel) {
    this.echecsMotDePasseActuel = echecsMotDePasseActuel;
    this.reauthentification = reauthentification;
    this.sessionsCompte = sessionsCompte;
    this.utilisateurRepository = utilisateurRepository;
    this.passwordEncoder = passwordEncoder;
    this.sessionRepository = sessionRepository;
    this.logAdminService = logAdminService;
  }

  /**
   * Retourne le profil de l'utilisateur courant.
   *
   * @param auth contexte d'authentification
   * @return le profil (id, email, identifiant, pendingEmail)
   */
  @GetMapping("/profile")
  public ResponseEntity<ProfilUtilisateur> lireProfil(final Authentication auth) {
    final UtilisateurDetails details = utilisateur(auth);
    return utilisateurRepository
        .lireEmails(details.id())
        .map(e ->
            new ProfilUtilisateur(
                details.id(),
                e.email(),
                details.identifiant(),
                e.pendingEmail(),
                utilisateurRepository.deuxFacteursActif(details.id())))
        .map(ResponseEntity::ok)
        .orElse(ResponseEntity.notFound().build());
  }

  /**
   * Indique si la double authentification est activée, lu en base :
   * le principal de la session est figé à la connexion.
   *
   * @param userId identifiant de l'utilisateur
   * @return vrai si la double authentification est activée
   */
  public boolean deuxFacteursActif(final String userId) {
    return utilisateurRepository.deuxFacteursActif(userId);
  }

  /**
   * Change l'identifiant : ferme les autres sessions, renomme celle en cours.
   * @param requete identifiant, mot de passe actuel, code 2FA éventuel
   * @param auth contexte d'authentification
   * @param httpRequest requête dont la session est conservée
   * @return 200 si mis à jour, 400 si invalide ou déjà utilisé, 422 ou
   *     429 si la ré-authentification est refusée
   */
  @PatchMapping("/identifiant")
  public ResponseEntity<Map<String, Object>> majIdentifiant(
      @Valid @RequestBody final RequeteIdentifiant requete,
      final Authentication auth,
      final HttpServletRequest httpRequest) {
    final UtilisateurDetails details = utilisateur(auth);
    final String userId = details.id();
    final String identifiant = RegleIdentifiant.valider(requete.identifiant());
    reauthentification.exiger(details, requete.motDePasse(), requete.codeTotp());

    if (utilisateurRepository.identifiantDejaUtilise(identifiant, userId)) {
      return erreur(400, "Cet identifiant est déjà utilisé.");
    }

    utilisateurRepository.majIdentifiant(userId, identifiant);
    reporterIdentifiantSurLesSessions(details, identifiant, httpRequest.getSession(false));
    return ResponseEntity.ok(Map.of("succes", "identifiant"));
  }

  /**
   * Change le mot de passe et révoque toutes les sessions actives (tous
   * appareils, pas seulement la requête en cours).
   * @param requete corps JSON avec motDePasseActuel/Nouveau
   * @param auth contexte d'authentification
   * @return 200 si changé, 400 si invalide/mdp actuel incorrect, 429 après 5
   *     mots de passe actuels incorrects en 15 minutes
   */
  @PostMapping("/password")
  public ResponseEntity<Map<String, Object>> changerMotDePasse(
      @Valid @RequestBody final RequeteMotDePasse requete, final Authentication auth) {
    final UtilisateurDetails details = utilisateur(auth);

    if (requete.motDePasseActuel() == null || requete.motDePasseNouveau() == null) {
      return erreur(400, "Tous les champs sont obligatoires.");
    }
    if (requete.motDePasseNouveau().length() < ReglesCommunes.LONGUEUR_MIN_MOT_DE_PASSE) {
      return erreur(
          400,
          "Le nouveau mot de passe doit contenir au moins "
              + ReglesCommunes.LONGUEUR_MIN_MOT_DE_PASSE
              + " caractères.");
    }
    // La tentative est comptée avant la vérification : des requêtes simultanées ne
    // passent pas toutes sous le plafond.
    if (!echecsMotDePasseActuel.autoriser(details.id())) {
      return erreur(429, "Trop de tentatives. Réessayez dans quelques minutes.");
    }
    if (!passwordEncoder.matches(requete.motDePasseActuel(), details.motDePasse())) {
      if (echecsMotDePasseActuel.estEpuise(details.id())) {
        logAdminService.logAdmin(
            "warn",
            "auth",
            "Changement de mot de passe bloqué après échecs répétés : " + details.identifiant(),
            Map.of("userId", details.id()));
      }
      return erreur(400, "Mot de passe actuel incorrect.");
    }
    echecsMotDePasseActuel.oublier(details.id());

    utilisateurRepository.changerMotDePasse(
        details.id(), passwordEncoder.encode(requete.motDePasseNouveau()));

    sessionRepository
        .findByPrincipalName(identifiantCourant(details))
        .keySet()
        .forEach(sessionRepository::deleteById);
    SecurityContextHolder.clearContext();

    return ResponseEntity.ok(Map.of("succes", "motDePasse"));
  }

  /**
   * Active le TOTP pour l'utilisateur.
   *
   * @param userId identifiant de l'utilisateur
   * @param secret le secret Base32 à persister
   */
  public void activerTotp(final String userId, final String secret) {
    utilisateurRepository.activerTotp(userId, secret);
  }

  /**
   * Retourne le secret TOTP stocké.
   *
   * @param userId identifiant de l'utilisateur
   * @return le secret Base32, ou {@code null} si absent
   */
  public String lireSecretTotp(final String userId) {
    return utilisateurRepository.lireSecretTotp(userId);
  }

  /**
   * Désactive le TOTP.
   *
   * @param userId identifiant de l'utilisateur
   */
  public void desactiverTotp(final String userId) {
    utilisateurRepository.desactiverTotp(userId);
  }

  /**
   * Supprime le compte courant (cascade), interdit si seul
   * admin de l'instance (409).
   * @param requete mot de passe actuel, code 2FA éventuel
   * @param auth contexte d'authentification
   * @param httpRequest pour invalider la session
   * @return 204 si supprimé, 409 si dernier admin, 422 ou 429 si refusé
   */
  @DeleteMapping
  public ResponseEntity<?> supprimerCompte(
      @Valid @RequestBody final RequeteSuppressionCompte requete,
      final Authentication auth,
      final HttpServletRequest httpRequest) {
    final UtilisateurDetails details = utilisateur(auth);
    reauthentification.exiger(details, requete.motDePasse(), requete.codeTotp());
    final String identifiantSessions = identifiantCourant(details);
    if (!utilisateurRepository.supprimerSaufDernierAdmin(details.id())) {
      return erreur(409, "Impossible de supprimer le seul compte administrateur de l'instance.");
    }
    sessionsCompte.supprimerToutes(identifiantSessions);
    final HttpSession session = httpRequest.getSession(false);
    if (session != null) {
      session.invalidate();
    }
    SecurityContextHolder.clearContext();
    return ResponseEntity.noContent().build();
  }

  private static UtilisateurDetails utilisateur(final Authentication auth) {
    return (UtilisateurDetails) auth.getPrincipal();
  }

  // Un contexte figé réécrirait l'ancien identifiant à la requête suivante.
  private void reporterIdentifiantSurLesSessions(
      final UtilisateurDetails details, final String nouveau, final HttpSession courante) {
    final String idCourant = courante == null ? null : courante.getId();
    sessionRepository.findByPrincipalName(nouveau).keySet().stream()
        .filter(id -> !id.equals(idCourant))
        .forEach(sessionRepository::deleteById);
    if (courante == null) {
      return;
    }
    final UtilisateurDetails renomme =
        new UtilisateurDetails(
            details.id(),
            nouveau,
            details.email(),
            details.motDePasse(),
            details.role(),
            details.twoFactorActif(),
            details.doitChangerCredentials(),
            details.verrouille());
    final SecurityContext contexte = SecurityContextHolder.createEmptyContext();
    contexte.setAuthentication(
        UsernamePasswordAuthenticationToken.authenticated(renomme, null, renomme.getAuthorities()));
    SecurityContextHolder.setContext(contexte);
    courante.setAttribute(
        HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, contexte);
  }

  // Les sessions sont rangées sous l'identifiant courant, pas sous celui figé à la
  // connexion.
  private String identifiantCourant(final UtilisateurDetails details) {
    return Objects.requireNonNullElse(
        utilisateurRepository.lireIdentifiant(details.id()), details.identifiant());
  }
}
