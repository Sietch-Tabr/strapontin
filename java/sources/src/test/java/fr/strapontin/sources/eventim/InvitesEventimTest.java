/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.eventim;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class InvitesEventimTest {

  private static List<Map<String, String>> attractions(final String... noms) {
    return Arrays.stream(noms).map(n -> Map.of("name", n)).toList();
  }

  // Eventim attache les têtes d'affiche du festival (Cascadeur, Suzane, Benjamin Biolay) à toutes
  // ses soirées : seules celles que le titre nomme y jouent.
  @Test
  void depuis_festival_garderLesSeulsArtistesNommesParLeTitre() {
    assertEquals(
        List.of("Sébastien Tellier", "Dressed Like Boys"),
        InvitesEventim.depuis(
            "Sébastien Tellier + Yael Naim + Dressed like boys - Les Rendez-Vous Soniques #17",
            attractions(
                "Cascadeur",
                "Les Rendez-Vous Soniques",
                "Suzane",
                "Benjamin Biolay",
                "Yael Naim",
                "Sébastien Tellier",
                "Dressed Like Boys"),
            "Yael Naim"));
  }

  @Test
  void depuis_nomDeGroupeAvecEsperluette_resteUnSeulArtiste() {
    assertEquals(
        List.of(),
        InvitesEventim.depuis(
            "Mumford & Sons - Tournée", attractions("Mumford & Sons"), "Mumford & Sons"));
  }

  // « Vitaa & Slimane » trouvé par l'une ou l'autre recherche donne la même fiche.
  @Test
  void principalDuPlateau_titreANomsMultiples_memePrincipalQuelleQueLaRecherche() {
    final String titre = "Vitaa & Slimane - Versus Tour II";
    final List<Map<String, String>> attractions = attractions("Vitaa", "Slimane");

    assertEquals("Vitaa", InvitesEventim.principalDuPlateau(titre, attractions, "Slimane"));
    assertEquals("Vitaa", InvitesEventim.principalDuPlateau(titre, attractions, "Vitaa"));
    assertEquals(List.of("Slimane"), InvitesEventim.depuis(titre, attractions, "Vitaa"));
  }

  // L'ordre des attractions de l'API ne décide pas : le premier nom du titre est le principal.
  @Test
  void principalDuPlateau_apiDansUnAutreOrdreQueLeTitre_suitLOrdreDuTitre() {
    assertEquals(
        "Vitaa",
        InvitesEventim.principalDuPlateau(
            "Vitaa & Slimane - Versus Tour II", attractions("Slimane", "Vitaa"), "Slimane"));
  }

  @Test
  void principalDuPlateau_artisteRechercheAbsentDuTitre_resteLArtisteRecherche() {
    assertEquals(
        "Zaz",
        InvitesEventim.principalDuPlateau(
            "Vitaa & Slimane - Versus Tour II", attractions("Vitaa", "Slimane"), "Zaz"));
  }

  @Test
  void depuis_titreDuSeulFestival_aucunInvite() {
    assertEquals(
        List.of(),
        InvitesEventim.depuis(
            "Nancy Jazz Pulsations",
            attractions("Nancy Jazz Pulsations"),
            "Nancy Jazz Pulsations"));
  }
}
