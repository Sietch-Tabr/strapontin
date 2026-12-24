/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import fr.strapontin.core.EmpreinteJournal;
import fr.strapontin.core.GenerateurSecrets;
import fr.strapontin.web.ApresCommit;
import fr.strapontin.web.ErreurMetier;
import fr.strapontin.web.email.EmailService;
import fr.strapontin.web.invitation.InvitationUtilisateurService;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service d'authentification et de réinitialisation de mot
 * de passe (détail : CLAUDE.md, Authentification).
 * @since 2.1.0
 * @author Kwaite
 */
@Service
public class AuthService {

  private static final Logger LOG = LoggerFactory.getLogger(AuthService.class);
  private static final SecureRandom RNG = new SecureRandom();
  private static final String PREFIXE_INVITATION = "invite:";

  private final VerificationRepository verificationRepository;
  private final EmailService emailService;
  private final PasswordEncoder passwordEncoder;
  private final FindByIndexNameSessionRepository<? extends Session> sessionRepository;
  private final InvitationUtilisateurService invitations;

  /**
   * @param verificationRepository accès aux tokens de vérification
   * @param emailService service d'envoi d'emails
   * @param passwordEncoder encodeur bcrypt
   * @param sessionRepository dépôt de sessions JDBC (révocation après reset)
   * @param invitations invitations d'utilisateurs (compte créé à l'activation)
   */
  public AuthService(
      final VerificationRepository verificationRepository,
      final EmailService emailService,
      final PasswordEncoder passwordEncoder,
      final FindByIndexNameSessionRepository<? extends Session> sessionRepository,
      final InvitationUtilisateurService invitations) {
    this.verificationRepository = verificationRepository;
    this.emailService = emailService;
    this.passwordEncoder = passwordEncoder;
    this.sessionRepository = sessionRepository;
    this.invitations = invitations;
  }

  /**
   * @return {@code true} si le quota d'envoi empêche tout e-mail
   */
  public boolean envoiImpossible() {
    return emailService.quotaEpuise();
  }

  /**
   * Déclenche un email de réinitialisation de mot de passe.
   *
   * <p>Sans effet pour un email inconnu (anti-énumération) ; un compte jamais
   * activé reçoit un lien d'invitation à la place de l'ancien.
   * @param email adresse email (déjà normalisée)
   * @param baseUrl URL de base de l'application pour construire le lien de reset
   */
  @Transactional
  public void motDePasseOublie(final String email, final String baseUrl) {
    if (!verificationRepository.utilisateurExistePourEmail(email)) {
      return;
    }

    final boolean aActiver = verificationRepository.compteEnAttenteActivation(email);
    final String prefixe = (aActiver ? PREFIXE_INVITATION : "reset:") + email;
    verificationRepository.supprimerParIdentifiant(prefixe);

    final String token = genererToken(32);
    final String tokenId = UUID.randomUUID().toString();
    final Instant expiresAt =
        Instant.now().plus(aActiver ? Duration.ofDays(7) : Duration.ofHours(1));

    verificationRepository.inserer(tokenId, prefixe, GenerateurSecrets.sha256Hex(token), expiresAt);

    final String lienReset = baseUrl + "/reset-password?token=" + token;
    ApresCommit.executer(() -> {
      if (aActiver) {
        emailService.envoyerInvitation(email, lienReset);
      } else {
        emailService.envoyerResetMotDePasse(email, lienReset);
      }
    });
    LOG.debug("Email reset MDP envoyé pour email hashé {}", EmpreinteJournal.empreinteDe(email));
  }

  /**
   * Indique si un token est de type invitation, sans le consommer.
   *
   * @param token token brut (non hashé)
   * @return {@code true} si le token est de type {@code invite:}
   */
  public boolean estTokenInvite(final String token) {
    return invitations.estLienInvitation(token)
        || verificationRepository
            .lireIdentifiantParTokenHash(GenerateurSecrets.sha256Hex(token))
            .map(s -> s.startsWith(PREFIXE_INVITATION))
            .orElse(false);
  }

  /**
   * Active un compte invité, identifiant+mdp en une opération.
   * @param token token brut, doit être de type {@code invite:}
   * @param identifiant identifiant choisi (normalisé, format validé)
   * @param motDePasse mot de passe en clair (longueur validée)
   * @return l'identifiant normalisé, pour l'auto-login en aval
   * @throws ErreurMetier si token invalide/expiré/non-invite ou identifiant pris
   */
  @Transactional
  public String activerCompteInvite(
      final String token, final String identifiant, final String motDePasse) {
    final Optional<String> compteCree = invitations.activer(token, identifiant, motDePasse);
    if (compteCree.isPresent()) {
      return compteCree.get();
    }
    final String tokenHash = GenerateurSecrets.sha256Hex(token);
    final String fullIdentifiant =
        verificationRepository
            .lireIdentifiantParTokenHash(tokenHash)
            .orElseThrow(() ->
                new ErreurMetier("Lien invalide ou expiré. Recommencez depuis le formulaire."));

    if (!fullIdentifiant.startsWith(PREFIXE_INVITATION)) {
      throw new ErreurMetier("Ce lien n'est pas un lien d'invitation.");
    }

    final String email = fullIdentifiant.split(":", 2)[1];
    exigerCompteEnAttente(email);

    if (verificationRepository.identifiantDejaUtiliseParEmail(identifiant, email)) {
      throw new ErreurMetier("Cet identifiant est déjà utilisé.");
    }

    LOG.info("Activation compte invitation : emailHash={}", EmpreinteJournal.empreinteDe(email));
    verificationRepository.majMotDePasseParEmail(
        email, Objects.requireNonNull(passwordEncoder.encode(motDePasse)));
    verificationRepository.supprimerParIdentifiant("reset:" + email);
    // Avant le renommage : les sessions portent encore l'ancien identifiant.
    revoquerSessionsUtilisateur(email);
    try {
      verificationRepository.majUsernameEtActiverParEmail(email, identifiant);
    } catch (DataIntegrityViolationException e) {
      // Race entre le contrôle ci-dessus et cet UPDATE : deux invitations
      // concurrentes ont pu choisir le même identifiant entre-temps.
      final ErreurMetier erreur = new ErreurMetier("Cet identifiant est déjà utilisé.");
      erreur.initCause(e);
      throw erreur;
    }
    verificationRepository.supprimerParTokenHash(tokenHash);

    return identifiant;
  }

  /**
   * Réinitialise le mot de passe via un token de vérification. Un lien
   * d'invitation ne vaut que tant que le compte n'est pas activé.
   *
   * @param token token brut (non hashé)
   * @param motDePasse nouveau mot de passe en clair
   * @throws ErreurMetier si le token est invalide ou expiré
   */
  @Transactional
  public void reinitialiserMotDePasse(final String token, final String motDePasse) {
    final String tokenHash = GenerateurSecrets.sha256Hex(token);
    final String identifiant =
        verificationRepository
            .lireIdentifiantParTokenHash(tokenHash)
            .orElseThrow(() ->
                new ErreurMetier("Lien invalide ou expiré. Recommencez depuis le formulaire."));

    final boolean estInvitation = identifiant.startsWith(PREFIXE_INVITATION);
    if (estInvitation) {
      throw new ErreurMetier("Ce lien crée un compte : rouvrez-le pour choisir votre identifiant.");
    }
    final String email = identifiant.contains(":") ? identifiant.split(":", 2)[1] : identifiant;
    LOG.info(
        "Réinitialisation mot de passe : type={}, emailHash={}",
        "reset",
        EmpreinteJournal.empreinteDe(email));
    verificationRepository.majMotDePasseParEmail(
        email, Objects.requireNonNull(passwordEncoder.encode(motDePasse)));
    verificationRepository.majMustChangeFalseParEmail(email);
    verificationRepository.supprimerParIdentifiant(PREFIXE_INVITATION + email);
    verificationRepository.supprimerParTokenHash(tokenHash);
    revoquerSessionsUtilisateur(email);
    // Un appareil retenu avant la réinitialisation peut être celui d'un intrus.
    verificationRepository.oublierAppareils(email);
  }

  private void exigerCompteEnAttente(final String email) {
    if (!verificationRepository.compteEnAttenteActivation(email)) {
      throw new ErreurMetier("Lien invalide ou expiré. Recommencez depuis le formulaire.");
    }
  }

  private void revoquerSessionsUtilisateur(final String email) {
    verificationRepository
        .lireUsernameParEmail(email)
        .ifPresent(username ->
            sessionRepository
                .findByPrincipalName(username)
                .keySet()
                .forEach(sessionRepository::deleteById));
  }

  private static String genererToken(final int nbOctets) {
    final byte[] octets = new byte[nbOctets];
    RNG.nextBytes(octets);
    final StringBuilder sb = new StringBuilder();
    for (final byte b : octets) {
      sb.append(String.format("%02x", b));
    }
    return sb.toString();
  }
}
