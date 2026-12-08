/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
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
      verrouillage.autoriser(identifiant, adresse);
    }
  }

  @Test
  void autoriser_unEssaiDeMoinsQueLeSeuil_autoriseLeDernier() {
    final VerrouillageConnexion verrouillage = new VerrouillageConnexion();

    echouer(verrouillage, "alice", "192.0.2.10", VerrouillageConnexion.MAX_ECHECS - 1);

    assertFalse(verrouillage.estEpuise("alice", "192.0.2.10"));
    assertTrue(verrouillage.autoriser("alice", "192.0.2.10"));
    assertTrue(verrouillage.estEpuise("alice", "192.0.2.10"));
  }

  @Test
  void autoriser_seuilAtteint_refuseLaTentativeSuivante() {
    final VerrouillageConnexion verrouillage = new VerrouillageConnexion();

    epuiser(verrouillage, "alice", "192.0.2.10");

    assertFalse(verrouillage.autoriser("alice", "192.0.2.10"));
  }

  @Test
  void autoriser_tentativesSimultanees_neDepassentJamaisLeSeuil() throws Exception {
    final VerrouillageConnexion verrouillage = new VerrouillageConnexion();
    final int appels = 40;
    final AtomicInteger autorisees = new AtomicInteger();
    final CountDownLatch depart = new CountDownLatch(1);
    final ExecutorService pool = Executors.newFixedThreadPool(appels);
    try {
      final List<Future<?>> taches = new ArrayList<>();
      for (int i = 0; i < appels; i++) {
        taches.add(
            pool.submit(
                () -> {
                  depart.await();
                  if (verrouillage.autoriser("alice", "192.0.2.10")) {
                    autorisees.incrementAndGet();
                  }
                  return null;
                }));
      }
      depart.countDown();
      for (final Future<?> tache : taches) {
        tache.get();
      }
    } finally {
      pool.shutdownNow();
    }

    assertEquals(VerrouillageConnexion.MAX_ECHECS, autorisees.get());
  }

  @Test
  void estVerrouille_adressesIpv6DuMemePrefixe64_partagentLeVerrou() {
    final VerrouillageConnexion verrouillage = new VerrouillageConnexion();

    epuiser(verrouillage, "alice", "2001:db8:1:2:aaaa:bbbb:cccc:1");

    assertTrue(verrouillage.estEpuise("alice", "2001:db8:1:2:dddd:eeee:ffff:9"));
  }

  @Test
  void estVerrouille_adressesIpv6DePrefixesDifferents_neSePartagentPas() {
    final VerrouillageConnexion verrouillage = new VerrouillageConnexion();

    epuiser(verrouillage, "alice", "2001:db8:1:2:aaaa:bbbb:cccc:1");

    assertFalse(verrouillage.estEpuise("alice", "2001:db8:1:3:aaaa:bbbb:cccc:1"));
  }

  @Test
  void estVerrouille_autreIdentifiantSurLaMemeAdresse_neSubitPasLeVerrou() {
    final VerrouillageConnexion verrouillage = new VerrouillageConnexion();

    epuiser(verrouillage, "alice", "192.0.2.10");

    assertFalse(verrouillage.estEpuise("bob", "192.0.2.10"));
  }
}
