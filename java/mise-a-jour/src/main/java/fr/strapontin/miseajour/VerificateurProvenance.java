/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.miseajour;

import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Vérifie qu'un fichier a bien été produit par l'identité attendue.
 *
 * @since 3.2.0
 * @author Kwaite
 */
@FunctionalInterface
public interface VerificateurProvenance {

  /**
   * Vérifie la provenance d'un fichier.
   *
   * @param fichier fichier à contrôler
   * @param identite identité attendue du workflow
   * @throws ProvenanceException si la provenance n'est pas prouvée
   */
  void verifier(Path fichier, IdentiteAttendue identite);

  /**
   * Vérificateur construit au premier contrôle : un échec de construction se
   * produit alors pendant l'installation, qui sait le rapporter.
   *
   * @param fabrique construit le vérificateur réel
   * @return le vérificateur différé
   */
  static VerificateurProvenance differe(final Supplier<VerificateurProvenance> fabrique) {
    Objects.requireNonNull(fabrique, "fabrique");
    final AtomicReference<VerificateurProvenance> construit = new AtomicReference<>();
    return (fichier, identite) -> {
      VerificateurProvenance reel = construit.get();
      if (reel == null) {
        reel = fabrique.get();
        construit.set(reel);
      }
      reel.verifier(fichier, identite);
    };
  }
}
