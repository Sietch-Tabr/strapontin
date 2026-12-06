/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
  void sujetEmail_annoncesSeules_donneLeNombre() {
    assertEquals(
        "2 nouveaux concerts correspondent à vos préférences",
        CompositionMessage.sujetEmail(List.of(concert("A", null), concert("B", null))));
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
