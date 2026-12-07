/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.utilisateur;

import fr.strapontin.web.ErreurMetier;
import fr.strapontin.web.admin.LogAdminService;
import fr.strapontin.web.securite.LimiteurDebit;
import fr.strapontin.web.securite.TotpService;
import fr.strapontin.web.securite.UtilisateurDetails;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Ré-authentification avant une action qui change l'identité d'un compte ou
 * le supprime : mot de passe et code de double authentification éventuel.
 * Cinq échecs en quinze minutes bloquent les essais : une session volée ne
 * peut pas deviner le mot de passe.
 * @since 3.2.3
 * @author Kwaite
 */
@Component
public class ReauthentificationCompte {

  /* package-private : lu par les tests (même package). */
  static final int MAX_ECHECS = 5;
  private static final Duration FENETRE = Duration.ofMinutes(15);

  private final PasswordEncoder passwordEncoder;
  private final TotpService totpService;
  private final UtilisateurRepository utilisateurRepository;
  private final LogAdminService logAdminService;
  private final LimiteurDebit echecs =
      new LimiteurDebit(MAX_ECHECS, FENETRE, FENETRE.plusMinutes(5), 10_000);

  /**
   * @param passwordEncoder vérification du mot de passe
   * @param totpService vérification du code de double authentification
   * @param utilisateurRepository état et secret de double authentification
   * @param logAdminService journalisation des refus
   */
  public ReauthentificationCompte(
      final PasswordEncoder passwordEncoder,
      final TotpService totpService,
      final UtilisateurRepository utilisateurRepository,
      final LogAdminService logAdminService) {
    this.passwordEncoder = passwordEncoder;
    this.totpService = totpService;
    this.utilisateurRepository = utilisateurRepository;
    this.logAdminService = logAdminService;
  }

  /**
   * Exige le mot de passe actuel et, si elle est activée, le code de double
   * authentification.
   * @param utilisateur utilisateur de la session
   * @param motDePasse mot de passe saisi
   * @param codeTotp code saisi, ignoré sans double authentification
   * @throws ErreurMetier 422 secret absent ou faux, 429 trop d'échecs
   */
  public void exiger(
      final UtilisateurDetails utilisateur, final String motDePasse, final String codeTotp) {
    Objects.requireNonNull(utilisateur, "utilisateur");
    final boolean totpActif = utilisateurRepository.deuxFacteursActif(utilisateur.id());
    // Un code oublié ne compte pas : aucune vérification n'a eu lieu.
    exigerCodeSaisi(totpActif, codeTotp);
    // La tentative est comptée avant toute vérification : des requêtes simultanées ne
    // passent pas toutes sous le plafond.
    if (!echecs.autoriser(utilisateur.id())) {
      throw new ErreurMetier("Trop de tentatives : réessayez dans quelques minutes.", 429);
    }
    // Les deux contrôles sont toujours faits : la réponse ne dit pas lequel est faux.
    final boolean motDePasseValide = motDePasseJuste(utilisateur, motDePasse);
    final boolean codeValide = !totpActif || codeTotpValide(utilisateur.id(), codeTotp);
    if (!motDePasseValide || !codeValide) {
      logAdminService.logAdmin(
          "warn",
          "auth",
          "Ré-authentification refusée : " + utilisateur.identifiant(),
          Map.of("userId", utilisateur.id()));
      throw new ErreurMetier("Mot de passe ou code incorrect.", 422);
    }
    echecs.oublier(utilisateur.id());
  }

  private static void exigerCodeSaisi(final boolean totpActif, final String codeTotp) {
    if (totpActif && (codeTotp == null || codeTotp.isBlank())) {
      throw new ErreurMetier(
          "Saisissez aussi le code de votre application d'authentification.", 422);
    }
  }

  private boolean motDePasseJuste(final UtilisateurDetails utilisateur, final String motDePasse) {
    return motDePasse != null && passwordEncoder.matches(motDePasse, utilisateur.motDePasse());
  }

  private boolean codeTotpValide(final String userId, final String code) {
    final String secret = utilisateurRepository.lireSecretTotp(userId);
    return secret != null && totpService.verifierCode(secret, code);
  }
}
