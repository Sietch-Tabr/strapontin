/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.enrichissement;

import java.util.Objects;
import java.util.Set;

/**
 * Distingue la variante orthographique d'un même nom d'artiste (espace en
 * plus ou en moins, lettre ajoutée ou retirée dans un mot long) d'un nom
 * voisin qui désigne un autre artiste (lettre remplacée, mot différent).
 * Les noms comparés sont déjà normalisés.
 * @since 3.2.6
 * @author Kwaite
 */
final class VarianteOrthographique {

  /** Longueur minimale du mot le plus court tolérant une lettre de plus. */
  private static final int LONGUEUR_MIN_MOT = 5;

  private static final Set<String> ARTICLES = Set.of("the", "les", "le", "la", "l");

  private VarianteOrthographique() {}

  /**
   * @param nom nom recherché, normalisé
   * @param candidat nom proposé par Deezer, normalisé
   * @return {@code true} si le candidat est une graphie du même nom
   */
  /* package-private : appelé par ResolveurNomCanonique (même package). */
  static boolean estVariante(final String nom, final String candidat) {
    Objects.requireNonNull(nom);
    Objects.requireNonNull(candidat);
    final String sansArticleNom = sansArticle(nom);
    final String sansArticleCandidat = sansArticle(candidat);
    if (sansArticleNom.equals(sansArticleCandidat)
        || sansEspaces(sansArticleNom).equals(sansEspaces(sansArticleCandidat))) {
      return true;
    }
    final String[] motsNom = sansArticleNom.split(" ");
    final String[] motsCandidat = sansArticleCandidat.split(" ");
    if (motsNom.length != motsCandidat.length) {
      return false;
    }
    int motsDifferents = 0;
    for (int i = 0; i < motsNom.length; i++) {
      if (motsNom[i].equals(motsCandidat[i])) {
        continue;
      }
      motsDifferents++;
      if (motsDifferents > 1 || !uneLettreDeDifference(motsNom[i], motsCandidat[i])) {
        return false;
      }
    }
    return true;
  }

  // « The Weeknd » et « Weeknd » : l'article initial ne compte pas.
  private static String sansArticle(final String texte) {
    final int espace = texte.indexOf(' ');
    return espace > 0 && ARTICLES.contains(texte.substring(0, espace))
        ? texte.substring(espace + 1)
        : texte;
  }

  private static String sansEspaces(final String texte) {
    return texte.replace(" ", "");
  }

  // Une lettre remplacée (Abba/Ebba) change de nom ; une lettre de plus
  // dans un mot assez long (Gauvin/Gauvain) reste une faute de frappe.
  private static boolean uneLettreDeDifference(final String court, final String autre) {
    final String petit = court.length() <= autre.length() ? court : autre;
    final String grand = petit.equals(court) ? autre : court;
    if (grand.length() - petit.length() != 1 || petit.length() < LONGUEUR_MIN_MOT) {
      return false;
    }
    int rang = 0;
    while (rang < petit.length() && petit.charAt(rang) == grand.charAt(rang)) {
      rang++;
    }
    return petit.substring(rang).equals(grand.substring(rang + 1));
  }
}
