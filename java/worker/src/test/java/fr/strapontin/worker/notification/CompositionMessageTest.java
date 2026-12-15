/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.strapontin.worker.notification.NotificationDigestService.ConcertNotif;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Sujet, titre et ordre d'un message qui réunit annulations et nouveaux concerts.
 *
 * @since 3.2.3
 * @author Kwaite
 */
class CompositionMessageTest {

  private static ConcertNotif concert(final String artiste, final String statut) {
    return new ConcertNotif(
        artiste,
        "2027-06-01",
        "Accor Arena",
        "Paris",
        null,
        "id",
        "norm",
        "ARTISTE",
        statut,
        false);
  }

  @Test
  void annulationsDabord_melange_metLesAnnulationsEnTeteSansChangerLOrdreRelatif() {
    final List<ConcertNotif> ordonnes =
        CompositionMessage.annulationsDabord(
            List.of(
                concert("A", null),
                concert("B", "cancelled"),
                concert("C", "presale"),
                concert("D", "cancelled_incertain")));

    assertEquals(
        List.of("B", "D", "A", "C"), ordonnes.stream().map(ConcertNotif::artiste).toList());
  }

  @Test
  void sujetEmail_unConcert_nommeArtisteSalleEtVille() {
    assertEquals(
        "A en concert à Accor Arena, Paris",
        CompositionMessage.sujetEmail(List.of(concert("A", null))));
  }

  @Test
  void sujetEmail_unConcertSansVille_nommeArtisteEtSalle() {
    final ConcertNotif sansVille =
        new ConcertNotif(
            "A", "2027-06-01", "Accor Arena", null, null, "id", "norm", "ARTISTE", null, false);

    assertEquals("A en concert à Accor Arena", CompositionMessage.sujetEmail(List.of(sansVille)));
  }

  @Test
  void sujetEmail_plusieursConcerts_nommeLePremierArtisteEtLeNombreDesAutres() {
    assertEquals(
        "A et 1 autre concert viennent d'être annoncés",
        CompositionMessage.sujetEmail(List.of(concert("A", null), concert("B", null))));
    assertEquals(
        "A et 2 autres concerts viennent d'être annoncés",
        CompositionMessage.sujetEmail(
            List.of(concert("A", null), concert("B", null), concert("C", null))));
  }

  @Test
  void titrePush_plusieursConcerts_suitLaFormuleDuSujet() {
    assertEquals(
        "A et 2 autres concerts viennent d'être annoncés",
        CompositionMessage.titrePush(
            List.of(concert("A", null), concert("B", null), concert("C", null))));
  }

  @Test
  void introductionEmail_annonces_ditPourquoiLeDestinataireLesRecoit() {
    final ConcertNotif deSalle =
        new ConcertNotif(
            "B", "2027-06-01", "Olympia", "Paris", null, "id", "norm", "SALLE", null, false);

    assertEquals(
        "Voici les nouveaux concerts de vos artistes suivis :",
        CompositionMessage.introductionEmail(List.of(concert("A", null))));
    assertEquals(
        "Voici les nouveaux concerts de vos salles suivies :",
        CompositionMessage.introductionEmail(List.of(deSalle)));
    assertEquals(
        "Voici les nouveaux concerts de vos artistes et de vos salles suivis :",
        CompositionMessage.introductionEmail(List.of(concert("A", null), deSalle)));
  }

  @Test
  void motif_concertsDeDeuxOrigines_distingueArtisteSuiviEtSalleSuivie() {
    final ConcertNotif deSalle =
        new ConcertNotif(
            "B", "2027-06-01", "Olympia", "Paris", null, "id", "norm", "SALLE", null, false);

    assertEquals("artiste suivi", CompositionMessage.motif(concert("A", null)));
    assertEquals("salle suivie", CompositionMessage.motif(deSalle));
  }

  @Test
  void construireTexteEmail_plusieursConcerts_listeLesConcertsAvecLeurMotifEtLeLien() {
    final ConcertNotif avecLien =
        new ConcertNotif(
            "A",
            "2027-06-01",
            "Accor Arena",
            "Paris",
            "https://billets.exemple/a",
            "id",
            "norm",
            "ARTISTE",
            "presale",
            false);

    final String texte =
        EmailDigestTemplate.construireTexteEmail(
            "Sujet", List.of(avecLien), "https://strapontin.exemple.fr", null);

    assertTrue(texte.startsWith("Sujet\n\nVoici les nouveaux concerts de vos artistes suivis :"));
    assertTrue(texte.contains("A\n  "));
    assertTrue(texte.contains("Accor Arena · Paris · artiste suivi · Prévente"));
    assertTrue(texte.contains("Billets : https://billets.exemple/a"));
    assertTrue(texte.contains("Gérer mes préférences : https://strapontin.exemple.fr/parametres"));
  }

  @Test
  void sujetEmail_annulationsSeules_donneLeNombre() {
    assertEquals(
        "2 annulations de concerts de vos artistes",
        CompositionMessage.sujetEmail(
            List.of(concert("A", "cancelled"), concert("B", "cancelled_incertain"))));
  }

  @Test
  void sujetEmail_uneAnnulationIncertaine_demandeConfirmation() {
    assertEquals(
        "Annulation d'un concert de vos artistes : à confirmer",
        CompositionMessage.sujetEmail(List.of(concert("A", "cancelled_incertain"))));
  }

  @Test
  void sujetEmail_annulationEtAnnonces_lesCompte() {
    assertEquals(
        "1 annulation et 2 nouveaux concerts",
        CompositionMessage.sujetEmail(
            List.of(concert("A", "cancelled"), concert("B", null), concert("C", "presale"))));
  }

  @Test
  void titrePush_annulationEtAnnonce_lesCompte() {
    assertEquals(
        "1 annulation et 1 nouveau concert",
        CompositionMessage.titrePush(List.of(concert("A", null), concert("B", "cancelled"))));
  }

  @Test
  void titrePush_uneAnnulationIncertaine_ditProbable() {
    assertEquals(
        "Annulation probable : Mika — Accor Arena",
        CompositionMessage.titrePush(List.of(concert("Mika", "cancelled_incertain"))));
  }

  @Test
  void titrePush_uneAnnulationConfirmee_ditAnnulation() {
    assertEquals(
        "Annulation : Mika — Accor Arena",
        CompositionMessage.titrePush(List.of(concert("Mika", "cancelled"))));
  }
}
