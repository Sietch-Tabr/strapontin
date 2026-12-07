/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.core;

/**
 * Mise en forme d'une saisie libre avant son écriture dans un journal : un
 * retour à la ligne ne peut pas forger une entrée, et une valeur démesurée
 * ne remplit pas le journal.
 * @since 3.2.3
 * @author Kwaite
 */
public final class SaisieJournal {

  private static final String SUITE = "…";

  private SaisieJournal() {}

  /**
   * Remplace les caractères de contrôle par une espace et borne la longueur.
   * @param valeur saisie à journaliser, éventuellement nulle
   * @param max longueur maximale conservée, suite comprise
   * @return la saisie neutralisée, ou une chaîne vide si elle est nulle
   */
  public static String neutraliser(final String valeur, final int max) {
    if (valeur == null) {
      return "";
    }
    // Marques bidirectionnelles (retournent l'affichage) et caractères invisibles
    // (masquent un contenu) remplacés.
    final String propre =
        valeur.replaceAll(
            "[\\p{Cntrl}\\u0085\\u061C\\u200B-\\u200F\\u2028\\u2029\\u2060\\u202A-\\u202E\\u2066-\\u2069]",
            " ");
    if (propre.length() <= max) {
      return propre;
    }
    int coupure = Math.max(0, max - SUITE.length());
    if (coupure > 0 && Character.isHighSurrogate(propre.charAt(coupure - 1))) {
      coupure--;
    }
    return propre.substring(0, coupure) + SUITE;
  }

  /**
   * Retire la requête et le fragment d'une adresse de page : ils peuvent
   * porter un jeton à usage unique.
   * @param adresse adresse de page, éventuellement nulle
   * @return l'adresse avant le premier {@code ?} ou {@code #}, vide si nulle
   */
  public static String sansRequete(final String adresse) {
    if (adresse == null) {
      return "";
    }
    final int coupure = adresse.indexOf('?');
    final int fragment = adresse.indexOf('#');
    final int fin = coupure < 0 ? fragment : fragment < 0 ? coupure : Math.min(coupure, fragment);
    return fin < 0 ? adresse : adresse.substring(0, fin);
  }
}
