/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import java.time.Duration;
import java.util.Locale;
import java.util.Objects;

/**
 * Compte les mots de passe faux par couple (identifiant, adresse) : un tiers
 * qui ignore le mot de passe ne bloque que sa propre adresse, jamais le
 * titulaire depuis la sienne.
 * @since 3.2.3
 * @author Kwaite
 */
final class VerrouillageConnexion {

  /* package-private : lu par les tests (même package). */
  static final int MAX_ECHECS = 10;
  private static final Duration FENETRE = Duration.ofMinutes(15);

  private final LimiteurDebit echecs =
      new LimiteurDebit(MAX_ECHECS, FENETRE, FENETRE.plusMinutes(5), 10_000);

  /* package-private : instancié par AuthController (même package). */
  VerrouillageConnexion() {
    super();
  }

  /**
   * @param identifiant identifiant saisi
   * @param adresse adresse distante de la requête
   * @return vrai si ce couple a épuisé ses essais
   */
  /* package-private : appelé par AuthController (même package). */
  boolean estVerrouille(final String identifiant, final String adresse) {
    return echecs.estEpuise(cle(identifiant, adresse));
  }

  /**
   * @param identifiant identifiant saisi
   * @param adresse adresse distante de la requête
   * @return vrai si cet échec vient d'épuiser les essais du couple
   */
  /* package-private : appelé par AuthController (même package). */
  boolean enregistrerEchec(final String identifiant, final String adresse) {
    return echecs.enregistrer(cle(identifiant, adresse));
  }

  /**
   * Remet à zéro les échecs d'un couple après une connexion réussie.
   * @param identifiant identifiant saisi
   * @param adresse adresse distante de la requête
   */
  /* package-private : appelé par AuthController (même package). */
  void effacer(final String identifiant, final String adresse) {
    echecs.oublier(cle(identifiant, adresse));
  }

  private static String cle(final String identifiant, final String adresse) {
    Objects.requireNonNull(identifiant, "identifiant");
    // Un client IPv6 contrôle tout son /64 : l'adresse brute rendrait le verrou
    // contournable.
    return identifiant.strip().toLowerCase(Locale.ROOT) + "|" + AdresseClient.cle(adresse);
  }
}
