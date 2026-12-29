/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import java.time.Instant;
import java.util.List;

/**
 * Entrée de la vue unifiée des signalements. detecteLe, details, autreSalle
 * (seconde salle d'un doublon), recommandation et decision peuvent être null.
 * @since 2.9.0
 * @author Kwaite
 */
public record EntreeSignalement(
    String categorie,
    String id,
    String type,
    EntiteSignalee entite,
    String confiance,
    Instant detecteLe,
    String details,
    EntiteSignalee autreSalle,
    Recommandation recommandation,
    DecisionPrise decision) {

  /* package-private : ajout d'une recommandation (même package). */
  EntreeSignalement avec(final Recommandation proposee) {
    return new EntreeSignalement(
        categorie, id, type, entite, confiance, detecteLe, details, autreSalle, proposee, decision);
  }

  /**
   * Entité concernée : salle, artiste, utilisateur, ou invariant (anomalie
   * globale, sans nom).
   */
  public record EntiteSignalee(String type, String id, String nom) {}

  /**
   * Correction que les données permettent de proposer.
   * @param action décision sur des fiches, {@code commune} ou {@code
   *     plusieursScenes}
   * @param valeurs fiches visées, ou commune à retenir
   * @param preuve ce qui la justifie
   */
  public record Recommandation(String action, List<String> valeurs, String preuve) {
    /** Copie la liste : l'appelant garde la sienne. */
    public Recommandation {
      valeurs = List.copyOf(valeurs);
    }
  }

  /**
   * Décision déjà prise sur le signalement.
   * @param resolution {@code corrigee} ou {@code ecartee}
   * @param motif ce qui a été décidé
   * @param priseLe date de la décision
   */
  public record DecisionPrise(String resolution, String motif, Instant priseLe) {}
}
