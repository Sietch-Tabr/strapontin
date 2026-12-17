/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.enrichissement;

import java.util.Objects;

/**
 * Distingue la variante orthographique d'un même nom d'artiste (espace en plus ou en moins, une
 * lettre ajoutée ou retirée dans un mot long) d'un nom voisin qui désigne un autre artiste (une
 * lettre remplacée, un mot différent). Les noms comparés sont déjà normalisés.
 * @since 3.2.6
 * @author Kwaite
 */
final class VarianteOrthographique {

  /** Longueur minimale du mot le plus court pour tolérer une lettre ajoutée ou retirée. */
  private static final int LONGUEUR_MIN_MOT = 5;

  private VarianteOrthographique() {}

  /**
   * @param nom nom recherché, normalisé
   * @param candidat nom proposé par Deezer, normalisé
   * @return {@code true} si le candidat est une graphie du même nom
   */
  static boolean estVariante(final String nom, final String candidat) {
    Objects.requireNonNull(nom);
    Objects.requireNonNull(candidat);
    if (nom.equals(candidat) || sansEspaces(nom).equals(sansEspaces(candidat))) {
      return true;
    }
    final String[] motsNom = nom.split(" ");
    final String[] motsCandidat = candidat.split(" ");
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

  private static String sansEspaces(final String texte) {
    return texte.replace(" ", "");
  }

  // Une lettre remplacée (Abba/Ebba) change de nom ; une lettre ajoutée ou retirée (Gauvin/Gauvain)
  // reste une faute de frappe, à condition que le mot soit assez long pour ne pas en devenir un
  // autre.
  private static boolean uneLettreDeDifference(final String court, final String autre) {
    final String petit = court.length() <= autre.length() ? court : autre;
    final String grand = petit == court ? autre : court;
    if (grand.length() - petit.length() != 1 || petit.length() < LONGUEUR_MIN_MOT) {
      return false;
    }
    int i = 0;
    while (i < petit.length() && petit.charAt(i) == grand.charAt(i)) {
      i++;
    }
    return petit.substring(i).equals(grand.substring(i + 1));
  }
}
