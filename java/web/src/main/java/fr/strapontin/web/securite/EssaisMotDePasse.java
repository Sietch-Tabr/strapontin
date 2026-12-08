/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import java.time.Duration;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * Budget d'essais de mot de passe d'un utilisateur déjà connecté, partagé par
 * tous les points d'entrée qui le vérifient : une session volée n'a pas un
 * budget par action.
 * @since 3.2.4
 * @author Kwaite
 */
@Component
public class EssaisMotDePasse {

  /** Nombre d'essais autorisés sur la fenêtre. */
  public static final int MAX_ECHECS = 5;

  private static final Duration FENETRE = Duration.ofMinutes(15);

  private final LimiteurDebit limiteur =
      new LimiteurDebit(MAX_ECHECS, FENETRE, FENETRE.plusMinutes(5), 10_000);

  /** Crée le budget, vide au démarrage. */
  public EssaisMotDePasse() {
    super();
  }

  /**
   * Compte un essai avant toute vérification : des requêtes simultanées ne
   * passent pas toutes sous le plafond.
   * @param userId identifiant de l'utilisateur
   * @return vrai si l'essai est autorisé, faux si le budget est épuisé
   */
  public boolean autoriser(final String userId) {
    return limiteur.autoriser(Objects.requireNonNull(userId, "userId"));
  }

  /**
   * @param userId identifiant de l'utilisateur
   * @return vrai si le budget est épuisé (un essai de plus serait refusé)
   */
  public boolean estEpuise(final String userId) {
    return limiteur.estEpuise(Objects.requireNonNull(userId, "userId"));
  }

  /**
   * Remet le budget à zéro après une vérification réussie.
   * @param userId identifiant de l'utilisateur
   */
  public void oublier(final String userId) {
    limiteur.oublier(Objects.requireNonNull(userId, "userId"));
  }
}
