/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Tests du verrouillage de connexion par couple identifiant et adresse.
 *
 * @since 3.2.3
 * @author Kwaite
 */
class VerrouillageConnexionTest {

  private static void epuiser(
      final VerrouillageConnexion verrouillage, final String identifiant, final String adresse) {
    echouer(verrouillage, identifiant, adresse, VerrouillageConnexion.MAX_ECHECS);
  }

  private static void echouer(
      final VerrouillageConnexion verrouillage,
      final String identifiant,
      final String adresse,
      final int nombre) {
    for (int i = 0; i < nombre; i++) {
      verrouillage.enregistrerEchec(identifiant, adresse);
    }
  }

  @Test
  void estVerrouille_unEchecDeMoinsQueLeSeuil_neVerrouillePas() {
    final VerrouillageConnexion verrouillage = new VerrouillageConnexion();

    echouer(verrouillage, "alice", "192.0.2.10", VerrouillageConnexion.MAX_ECHECS - 1);

    assertFalse(verrouillage.estVerrouille("alice", "192.0.2.10"));
  }

  @Test
  void estVerrouille_adressesIpv6DuMemePrefixe64_partagentLeVerrou() {
    final VerrouillageConnexion verrouillage = new VerrouillageConnexion();

    epuiser(verrouillage, "alice", "2001:db8:1:2:aaaa:bbbb:cccc:1");

    assertTrue(verrouillage.estVerrouille("alice", "2001:db8:1:2:dddd:eeee:ffff:9"));
  }

  @Test
  void estVerrouille_adressesIpv6DePrefixesDifferents_neSePartagentPas() {
    final VerrouillageConnexion verrouillage = new VerrouillageConnexion();

    epuiser(verrouillage, "alice", "2001:db8:1:2:aaaa:bbbb:cccc:1");

    assertFalse(verrouillage.estVerrouille("alice", "2001:db8:1:3:aaaa:bbbb:cccc:1"));
  }

  @Test
  void estVerrouille_autreIdentifiantSurLaMemeAdresse_neSubitPasLeVerrou() {
    final VerrouillageConnexion verrouillage = new VerrouillageConnexion();

    epuiser(verrouillage, "alice", "192.0.2.10");

    assertFalse(verrouillage.estVerrouille("bob", "192.0.2.10"));
  }
}
