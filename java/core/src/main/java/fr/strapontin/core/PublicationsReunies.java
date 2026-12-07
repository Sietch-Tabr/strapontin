/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.core;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Ce que le concert gardé d'un groupe de doublons reprend des autres
 * publications : leurs observations et leurs artistes invités.
 *
 * @since 3.2.3
 * @author Kwaite
 */
final class PublicationsReunies {

  private PublicationsReunies() {}

  // Le concert gardé n'écrit que sa propre observation : celles des autres
  // billetteries seraient figées à leur dernière écriture.
  /* package-private : appelé par Dedoublonner (même package). */
  static List<ObservationFusionnee> observationsAbsorbees(
      final ConcertEnrichi gagnant, final List<ConcertEnrichi> membres) {
    final Map<String, ObservationFusionnee> absorbees = new LinkedHashMap<>();
    for (final ConcertEnrichi membre : membres) {
      final ConcertBrut brut = membre.concert();
      if (brut.url() != null && !memePublication(gagnant.concert(), brut)) {
        ajouter(absorbees, new ObservationFusionnee(brut.source(), brut.url(), brut.statut()));
      }
      membre.observationsAbsorbees().stream()
          .filter(deja -> !memePublication(gagnant.concert(), deja))
          .forEach(deja -> ajouter(absorbees, deja));
    }
    return List.copyOf(absorbees.values());
  }

  // Deux billetteries ne publient pas le même plateau : le concert gardé les
  // garde tous.
  /* package-private : appelé par Dedoublonner (même package). */
  static List<String> plateauReuni(
      final String artistePrincipal, final List<ConcertEnrichi> membres) {
    final String principalNorm = Normalisation.normaliserTexte(artistePrincipal);
    final Map<String, String> invites = new LinkedHashMap<>();
    for (final ConcertEnrichi membre : membres) {
      for (final String nom : membre.concert().artistesInvites()) {
        final String norm = Normalisation.normaliserTexte(nom);
        if (!norm.isEmpty() && !norm.equals(principalNorm)) {
          invites.putIfAbsent(norm, nom);
        }
      }
    }
    return List.copyOf(invites.values());
  }

  private static void ajouter(
      final Map<String, ObservationFusionnee> absorbees, final ObservationFusionnee observation) {
    absorbees.putIfAbsent(observation.source() + "|" + observation.url(), observation);
  }

  private static boolean memePublication(final ConcertBrut gagnant, final ConcertBrut autre) {
    return gagnant.source().equals(autre.source()) && Objects.equals(gagnant.url(), autre.url());
  }

  private static boolean memePublication(
      final ConcertBrut gagnant, final ObservationFusionnee autre) {
    return gagnant.source().equals(autre.source()) && Objects.equals(gagnant.url(), autre.url());
  }
}
