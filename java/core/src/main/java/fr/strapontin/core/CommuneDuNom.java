/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.core;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Retire d'un nom de salle la commune qu'une billetterie y accole, avant la
 * comparaison de deux noms : deux lieux distincts d'une même commune à nom
 * composé ne se ressemblent plus par les seuls mots de la commune.
 * @since 3.2.2
 * @author Kwaite
 */
final class CommuneDuNom {

  private static final Pattern ESPACES = Pattern.compile("\\s+");
  // Moins de trois mots (« le mans ») se confondrait avec un mot du nom :
  // seule une commune composée est retirée.
  private static final int MOTS_MIN_COMMUNE = 3;

  private CommuneDuNom() {}

  /**
   * Noms débarrassés de leur commune composée, ou inchangés quand le retrait
   * ferait disparaître un mot qu'ils ont en commun.
   * @param nomA premier nom normalisé
   * @param nomB deuxième nom normalisé
   * @return les deux noms à comparer, dans l'ordre reçu
   */
  /* package-private : appelé par CorrespondanceSalle (même package). */
  static String[] sansCommune(final String nomA, final String nomB) {
    final String premier = sansBlocFinal(sansVilleRepetee(nomA), nomA, nomB);
    final String second = sansBlocFinal(sansVilleRepetee(nomB), nomB, nomA);
    final List<String> motsPremier = List.of(ESPACES.split(premier));
    final List<String> motsSecond = List.of(ESPACES.split(second));
    final int communs = motsDeFinCommuns(motsPremier, motsSecond);
    if (communs < MOTS_MIN_COMMUNE
        || communs == motsPremier.size()
        || communs == motsSecond.size()) {
      return new String[] {premier, second};
    }
    final String restePremier = debut(motsPremier, motsPremier.size() - communs);
    final String resteSecond = debut(motsSecond, motsSecond.size() - communs);
    return distinguent(restePremier, resteSecond)
        ? new String[] {restePremier, resteSecond}
        : new String[] {premier, second};
  }

  private static int motsDeFinCommuns(
      final List<String> motsPremier, final List<String> motsSecond) {
    int communs = 0;
    while (communs < motsPremier.size()
        && communs < motsSecond.size()
        && motsPremier
            .get(motsPremier.size() - 1 - communs)
            .equals(motsSecond.get(motsSecond.size() - 1 - communs))) {
      communs++;
    }
    return communs;
  }

  private static String debut(final List<String> mots, final int nombre) {
    return String.join(" ", mots.subList(0, nombre));
  }

  // Chaque reste garde un mot spécifique et ils n'en partagent aucun.
  private static boolean distinguent(final String restePremier, final String resteSecond) {
    final Set<String> specifiquesPremier = motsSpecifiques(restePremier);
    final Set<String> specifiquesSecond = motsSpecifiques(resteSecond);
    final Set<String> partages = new HashSet<>(specifiquesPremier);
    partages.retainAll(specifiquesSecond);
    return !specifiquesPremier.isEmpty() && !specifiquesSecond.isEmpty() && partages.isEmpty();
  }

  private static Set<String> motsSpecifiques(final String nom) {
    final Set<String> mots = new HashSet<>(CorrespondanceSalle.tokensSignificatifs(nom));
    mots.removeAll(CorrespondanceSalle.MOTS_GENERIQUES_SALLE);
    return mots;
  }

  // L'autre nom porte la commune une seule fois : elle en est retirée aussi,
  // pour comparer le lieu à lui-même.
  private static String sansBlocFinal(
      final String nomReduit, final String nomBrut, final String autre) {
    if (!nomReduit.equals(nomBrut)) {
      return nomReduit;
    }
    final String autreReduit = sansVilleRepetee(autre);
    if (autreReduit.equals(autre)) {
      return nomBrut;
    }
    final String bloc = autre.substring(autreReduit.length() + 1);
    final String blocUnique = bloc.substring(bloc.length() / 2).strip();
    return nomBrut.endsWith(" " + blocUnique)
        ? nomBrut.substring(0, nomBrut.length() - blocUnique.length() - 1)
        : nomBrut;
  }

  // Eventim répète la commune (« le safran brie comte robert brie comte
  // robert ») : le bloc répété est retiré, sans quoi il masque le nom.
  private static String sansVilleRepetee(final String nom) {
    final String[] mots = ESPACES.split(nom);
    for (int taille = mots.length / 2; taille >= MOTS_MIN_COMMUNE; taille--) {
      final int debutSecond = mots.length - taille;
      final int debutPremier = debutSecond - taille;
      if (debutPremier >= 1
          && Arrays.equals(mots, debutPremier, debutSecond, mots, debutSecond, mots.length)) {
        final String reste = debut(Arrays.asList(mots), debutPremier);
        return motsSpecifiques(reste).isEmpty() ? nom : reste;
      }
    }
    return nom;
  }
}
