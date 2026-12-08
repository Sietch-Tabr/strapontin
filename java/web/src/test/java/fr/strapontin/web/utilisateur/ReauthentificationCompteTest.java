/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.utilisateur;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fr.strapontin.web.ErreurMetier;
import fr.strapontin.web.admin.LogAdminService;
import fr.strapontin.web.securite.EssaisMotDePasse;
import fr.strapontin.web.securite.TotpService;
import fr.strapontin.web.securite.UtilisateurDetails;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Tests du contrôle du mot de passe et du code de double authentification.
 *
 * @since 3.2.3
 * @author Kwaite
 */
class ReauthentificationCompteTest {

  private final PasswordEncoder encodeur = mock(PasswordEncoder.class);
  private final TotpService totp = mock(TotpService.class);
  private final UtilisateurRepository depot = mock(UtilisateurRepository.class);
  private final LogAdminService journal = mock(LogAdminService.class);
  private final UtilisateurDetails utilisateur =
      new UtilisateurDetails("u1", "login", "u1@test.fr", "hash", "user", false, false, false);
  private ReauthentificationCompte reauthentification;

  @BeforeEach
  void preparer() {
    reauthentification =
        new ReauthentificationCompte(encodeur, totp, depot, journal, new EssaisMotDePasse());
    when(encodeur.matches("bon", "hash")).thenReturn(true);
  }

  @Test
  void exiger_sansDoubleAuthentificationEtBonMotDePasse_accepteSansJournalNiVerrou() {
    assertDoesNotThrow(() -> reauthentification.exiger(utilisateur, "bon", null));

    verify(journal, never()).logAdmin(any(), any(), any(), any());
  }

  @Test
  void exiger_succesJusteAvantLeSeuil_remetLeCompteurAZero() {
    for (int i = 0; i < ReauthentificationCompte.MAX_ECHECS - 1; i++) {
      assertThrows(ErreurMetier.class, () -> reauthentification.exiger(utilisateur, "faux", null));
    }
    assertDoesNotThrow(() -> reauthentification.exiger(utilisateur, "bon", null));
    for (int i = 0; i < ReauthentificationCompte.MAX_ECHECS - 1; i++) {
      assertThrows(ErreurMetier.class, () -> reauthentification.exiger(utilisateur, "faux", null));
    }

    assertDoesNotThrow(() -> reauthentification.exiger(utilisateur, "bon", null));
  }

  @Test
  void exiger_mauvaisMotDePasse_leve422EtJournalise() {
    final ErreurMetier erreur =
        assertThrows(
            ErreurMetier.class, () -> reauthentification.exiger(utilisateur, "faux", null));

    assertEquals(422, erreur.getStatus());
    verify(journal).logAdmin(any(), any(), any(), any());
  }

  @Test
  void exiger_doubleAuthentificationSansCode_leve422SansVerifierLeMotDePasse() {
    when(depot.deuxFacteursActif("u1")).thenReturn(true);

    final ErreurMetier erreur =
        assertThrows(ErreurMetier.class, () -> reauthentification.exiger(utilisateur, "bon", " "));

    assertEquals(422, erreur.getStatus());
    verify(encodeur, never()).matches(any(), any());
  }

  @Test
  void exiger_doubleAuthentificationCodeOublieAChaqueFois_neVerrouillePasLeTitulaire() {
    when(depot.deuxFacteursActif("u1")).thenReturn(true);
    when(depot.lireSecretTotp("u1")).thenReturn("SECRET");
    when(totp.verifierCode("SECRET", "123456")).thenReturn(true);

    for (int i = 0; i < 12; i++) {
      final ErreurMetier erreur =
          assertThrows(ErreurMetier.class, () -> reauthentification.exiger(utilisateur, "bon", ""));
      assertEquals(422, erreur.getStatus());
    }

    assertDoesNotThrow(() -> reauthentification.exiger(utilisateur, "bon", "123456"));
  }

  @Test
  void exiger_doubleAuthentificationCodeFaux_leve422() {
    when(depot.deuxFacteursActif("u1")).thenReturn(true);
    when(depot.lireSecretTotp("u1")).thenReturn("SECRET");
    when(totp.verifierCode("SECRET", "000000")).thenReturn(false);

    assertThrows(ErreurMetier.class, () -> reauthentification.exiger(utilisateur, "bon", "000000"));
  }

  @Test
  void exiger_doubleAuthentificationBonsSecrets_accepte() {
    when(depot.deuxFacteursActif("u1")).thenReturn(true);
    when(depot.lireSecretTotp("u1")).thenReturn("SECRET");
    when(totp.verifierCode("SECRET", "123456")).thenReturn(true);

    assertDoesNotThrow(() -> reauthentification.exiger(utilisateur, "bon", "123456"));

    verify(totp).verifierCode("SECRET", "123456");
    verify(journal, never()).logAdmin(any(), any(), any(), any());
  }

  @Test
  void exiger_seuilDEchecsAtteint_bloqueMemeAvecLeBonMotDePasse() {
    for (int i = 0; i < ReauthentificationCompte.MAX_ECHECS; i++) {
      assertThrows(ErreurMetier.class, () -> reauthentification.exiger(utilisateur, "faux", null));
    }

    final ErreurMetier erreur =
        assertThrows(ErreurMetier.class, () -> reauthentification.exiger(utilisateur, "bon", null));

    assertEquals(429, erreur.getStatus());
  }

  @Test
  void exiger_budgetPartageAvecUneAutreVerification_bloqueApresLeTotalDesEssais() {
    final EssaisMotDePasse partage = new EssaisMotDePasse();
    final ReauthentificationCompte premiere =
        new ReauthentificationCompte(encodeur, totp, depot, journal, partage);
    final ReauthentificationCompte seconde =
        new ReauthentificationCompte(encodeur, totp, depot, journal, partage);
    for (int i = 0; i < ReauthentificationCompte.MAX_ECHECS - 1; i++) {
      assertThrows(ErreurMetier.class, () -> premiere.exiger(utilisateur, "faux", null));
    }
    assertThrows(ErreurMetier.class, () -> seconde.exiger(utilisateur, "faux", null));

    final ErreurMetier erreur =
        assertThrows(ErreurMetier.class, () -> premiere.exiger(utilisateur, "bon", null));

    assertEquals(429, erreur.getStatus());
  }

  @Test
  void exiger_essaisSimultanes_neVerifientQueLeNombreMaximalDeMotsDePasse() throws Exception {
    final int essais = 4 * ReauthentificationCompte.MAX_ECHECS;
    final AtomicInteger verifications = new AtomicInteger();
    when(encodeur.matches("faux", "hash"))
        .thenAnswer(
            _ -> {
              verifications.incrementAndGet();
              TimeUnit.MILLISECONDS.sleep(200);
              return false;
            });
    final CountDownLatch depart = new CountDownLatch(1);
    final ExecutorService pool = Executors.newFixedThreadPool(essais);
    try {
      final List<Future<?>> taches = new ArrayList<>();
      for (int i = 0; i < essais; i++) {
        taches.add(
            pool.submit(
                () -> {
                  depart.await();
                  assertThrows(
                      ErreurMetier.class,
                      () -> reauthentification.exiger(utilisateur, "faux", null));
                  return null;
                }));
      }
      depart.countDown();
      for (final Future<?> tache : taches) {
        tache.get(10, TimeUnit.SECONDS);
      }
    } finally {
      pool.shutdownNow();
    }

    assertEquals(ReauthentificationCompte.MAX_ECHECS, verifications.get());
  }
}
