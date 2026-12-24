/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.notification;

import fr.strapontin.worker.notification.NotificationDigestService.ConcertNotif;
import java.util.ArrayList;
import java.util.List;

/**
 * Répartition des concerts d'un digest entre email et push : ce que chaque
 * canal doit encore, selon les cases cochées.
 *
 * @since 3.2.8
 * @author Kwaite
 */
final class CanauxDigest {

  /** Canal dont l'envoi reste dû. */
  /* package-private : utilisé par le chargement et le marquage. */
  enum Canal {
    /** Email. */
    EMAIL,
    /** Notification push. */
    PUSH
  }

  private CanauxDigest() {}

  /* package-private : clé d'un concert dû à un utilisateur. */
  static String cle(final String userId, final String concertId) {
    return userId + '|' + concertId;
  }

  /* package-private : appelé par NotificationDigestService (même package). */
  static List<ConcertNotif> restantDus(
      final String userId,
      final List<ConcertNotif> concerts,
      final MatchesNonNotifiesLoader.MatchesGroupes groupes,
      final Canal canal) {
    return concerts.stream()
        .filter(c -> groupes.canauxSeuls().getOrDefault(cle(userId, c.concertId()), canal) == canal)
        .toList();
  }

  // Dû pour l'artiste et la salle : part pour la case cochée.
  /* package-private : appelé par NotificationDigestService (même package). */
  static List<ConcertNotif> concertsDuCanal(
      final List<ConcertNotif> concerts, final boolean artistes, final boolean salles) {
    final List<ConcertNotif> retenus = new ArrayList<>();
    for (final ConcertNotif concert : concerts) {
      final boolean parArtiste = !CompositionMessage.SOURCE_SALLE.equals(concert.source());
      final boolean parSalle = !"ARTISTE".equals(concert.source());
      if (parArtiste && artistes) {
        retenus.add(avecSource(concert, "ARTISTE"));
      } else if (parSalle && salles) {
        retenus.add(avecSource(concert, CompositionMessage.SOURCE_SALLE));
      }
    }
    return retenus;
  }

  private static ConcertNotif avecSource(final ConcertNotif concert, final String source) {
    return new ConcertNotif(
        concert.artiste(),
        concert.date(),
        concert.salle(),
        concert.ville(),
        concert.url(),
        concert.concertId(),
        concert.artisteNorm(),
        source,
        concert.statut(),
        concert.dateAConfirmer());
  }
}
