/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Tests du budget d'essais de mot de passe partagé d'un utilisateur.
 *
 * @since 3.2.4
 * @author Kwaite
 */
class EssaisMotDePasseTest {

  private static void consommer(final EssaisMotDePasse essais, final String userId) {
    for (int i = 0; i < EssaisMotDePasse.MAX_ECHECS; i++) {
      assertTrue(essais.autoriser(userId));
    }
  }

  @Test
  void autoriser_budgetEpuise_refuseLEssaiSuivant() {
    final EssaisMotDePasse essais = new EssaisMotDePasse();

    consommer(essais, "u1");

    assertTrue(essais.estEpuise("u1"));
    assertFalse(essais.autoriser("u1"));
  }

  @Test
  void autoriser_autreUtilisateur_neSubitPasLeBudget() {
    final EssaisMotDePasse essais = new EssaisMotDePasse();

    consommer(essais, "u1");

    assertTrue(essais.autoriser("u2"));
  }

  @Test
  void oublier_apresReussite_rendTousLesEssais() {
    final EssaisMotDePasse essais = new EssaisMotDePasse();
    consommer(essais, "u1");

    essais.oublier("u1");

    assertFalse(essais.estEpuise("u1"));
    assertTrue(essais.autoriser("u1"));
  }

  @Test
  void autoriser_identifiantNul_refuseNul() {
    final EssaisMotDePasse essais = new EssaisMotDePasse();

    assertThrows(NullPointerException.class, () -> essais.autoriser(null));
  }
}
