/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.eventim;

import fr.strapontin.core.Normalisation;
import fr.strapontin.sources.PlateauSoiree;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Autres artistes d'une soirée Eventim. Eventim attache les têtes d'affiche
 * d'un festival à toutes ses soirées : seule une attraction que la partie
 * artistes du titre nomme y joue (« Sébastien Tellier + Yael Naim + Dressed
 * like boys - Les Rendez-Vous Soniques #17 »).
 * @since 3.0.4
 * @author Kwaite
 */
final class InvitesEventim {

  private static final String CLE_NOM = "name";

  private InvitesEventim() {}

  /**
   * Noms des attractions que le titre annonce, dans l'ordre du titre.
   * @param titre titre du produit
   * @param attractions attractions du produit (liste de tables), ou null
   * @return noms annoncés par le titre, vide si aucun
   */
  /* package-private : appelé par MapeurProduitEventim (même package). */
  static List<String> nomsAnnoncesParLeTitre(final String titre, final Object attractions) {
    if (titre == null || !(attractions instanceof List<?> liste)) {
      return List.of();
    }
    final String partie =
        " " + Normalisation.normaliserTexte(MapeurProduitEventim.extraireNomArtiste(titre)) + " ";
    final SortedMap<Integer, String> trouves = new TreeMap<>();
    for (final Object attraction : liste) {
      if (attraction instanceof Map<?, ?> donnees && donnees.get(CLE_NOM) instanceof String nom) {
        final String norm = Normalisation.normaliserTexte(nom);
        final int rang = partie.indexOf(" " + norm + " ");
        if (!norm.isEmpty() && rang >= 0) {
          trouves.put(rang, nom.strip());
        }
      }
    }
    return new ArrayList<>(trouves.values());
  }

  /**
   * Artiste principal d'un titre à plusieurs noms : le premier annoncé, quelle
   * que soit la recherche qui a trouvé le produit (« Vitaa & Slimane »).
   * @param titre titre du produit
   * @param attractions attractions du produit
   * @param artisteCherche nom recherché
   * @return le premier nom annoncé si le nom recherché en fait partie, sinon lui
   */
  /* package-private : appelé par MapeurProduitEventim (même package). */
  static String principalDuPlateau(
      final String titre, final Object attractions, final String artisteCherche) {
    final List<String> noms = nomsAnnoncesParLeTitre(titre, attractions);
    final String cherche = Normalisation.normaliserTexte(artisteCherche);
    final boolean cherchePresent =
        noms.size() >= 2
            && noms.stream().anyMatch(n -> Normalisation.normaliserTexte(n).equals(cherche));
    return cherchePresent ? noms.get(0) : artisteCherche;
  }

  /**
   * Artiste principal d'un titre qui annonce plusieurs noms, pour un produit
   * trouvé sans recherche d'artiste : le premier annoncé.
   * @param titre titre du produit
   * @param attractions attractions du produit
   * @param artisteParDefaut artiste tiré du titre quand il n'annonce qu'un nom
   * @return le premier nom annoncé (deux noms ou plus), sinon l'artiste par défaut
   */
  /* package-private : appelé par MapeurProduitEventim (même package). */
  static String principalDuTitre(
      final String titre, final Object attractions, final String artisteParDefaut) {
    final List<String> noms = nomsAnnoncesParLeTitre(titre, attractions);
    return noms.size() >= 2 ? noms.get(0) : artisteParDefaut;
  }

  /**
   * @param titre titre du produit Eventim
   * @param attractions attractions du produit, peut être null
   * @param artistePrincipal artiste retenu pour le concert
   * @return autres artistes nommés par le titre, dans l'ordre des attractions
   */
  /* package-private : appelé par MapeurProduitEventim (même package). */
  static List<String> depuis(
      final String titre, final Object attractions, final String artistePrincipal) {
    return PlateauSoiree.sansArtistePrincipal(
        nomsAnnoncesParLeTitre(titre, attractions), artistePrincipal);
  }
}
