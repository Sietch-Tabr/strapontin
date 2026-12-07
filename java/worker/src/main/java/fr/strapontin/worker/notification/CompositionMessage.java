/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.notification;

import fr.strapontin.worker.notification.NotificationDigestService.ConcertNotif;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Composition d'un message de notification : annulations d'abord, puis nouveaux
 * concerts, dans un seul message par cycle. Sujet, titre et introduction en
 * dépendent.
 *
 * @since 3.2.3
 * @author Kwaite
 */
final class CompositionMessage {

  private static final int UN_SEUL = 1;
  /* package-private : repris par EmailDigestTemplate (même package). */
  static final String ETIQUETTE_DATE_A_CONFIRMER = "Date à confirmer (pass de plusieurs jours)";
  private static final String PARAMETRE_CONCERTS = "concerts";
  /* package-private : origine « salle suivie » d'un concert (même package). */
  static final String SOURCE_SALLE = "SALLE";

  private CompositionMessage() {}

  /**
   * @param concerts concerts du message
   * @return les mêmes concerts, les annulations en tête, l'ordre relatif conservé
   */
  /* package-private : utilisé par les notifications (même package). */
  static List<ConcertNotif> annulationsDabord(final List<ConcertNotif> concerts) {
    Objects.requireNonNull(concerts, PARAMETRE_CONCERTS);
    final List<ConcertNotif> ordonnes = new ArrayList<>(concerts.size());
    concerts.stream().filter(CompositionMessage::estAnnulation).forEach(ordonnes::add);
    concerts.stream().filter(c -> !estAnnulation(c)).forEach(ordonnes::add);
    return ordonnes;
  }

  /**
   * @param concert concert du message
   * @return {@code true} si le message l'annonce annulé, certainement ou non
   */
  /* package-private : utilisé par les notifications (même package). */
  static boolean estAnnulation(final ConcertNotif concert) {
    return StatutNotification.estAnnulation(concert.statut());
  }

  /**
   * @param concerts concerts du message
   * @return le sujet de l'e-mail
   */
  /* package-private : utilisé par les notifications (même package). */
  static String sujetEmail(final List<ConcertNotif> concerts) {
    Objects.requireNonNull(concerts, PARAMETRE_CONCERTS);
    final int annulations = nombreAnnulations(concerts);
    final int annonces = concerts.size() - annulations;
    if (annulations == 0) {
      return annonce(concerts);
    }
    if (annonces > 0) {
      return resume(annulations, annonces);
    }
    final String base =
        annulations == UN_SEUL
            ? "Annulation d'un concert de vos artistes"
            : "%d annulations de concerts de vos artistes".formatted(annulations);
    return base + (toutesIncertaines(concerts) ? " : à confirmer" : "");
  }

  /**
   * @param concerts concerts du message
   * @return la phrase d'introduction de l'e-mail
   */
  /* package-private : utilisé par les notifications (même package). */
  static String introductionEmail(final List<ConcertNotif> concerts) {
    Objects.requireNonNull(concerts, PARAMETRE_CONCERTS);
    final int annulations = nombreAnnulations(concerts);
    if (annulations == 0) {
      return "Voici les nouveaux concerts " + suivis(concerts) + " :";
    }
    return annulations == concerts.size()
        ? "Voici les concerts annulés parmi ceux de vos artistes :"
        : "Voici ce qui change pour vos artistes :";
  }

  /**
   * @param concerts concerts du message, au moins un
   * @return le titre de la notification push
   */
  /* package-private : utilisé par les notifications (même package). */
  static String titrePush(final List<ConcertNotif> concerts) {
    Objects.requireNonNull(concerts, PARAMETRE_CONCERTS);
    final ConcertNotif premier = annulationsDabord(concerts).getFirst();
    final int annulations = nombreAnnulations(concerts);
    final int annonces = concerts.size() - annulations;
    final boolean seul = concerts.size() == UN_SEUL;
    if (annulations == 0) {
      return seul ? premier.artiste() + " — " + premier.salle() : annonce(concerts);
    }
    if (annonces > 0) {
      return resume(annulations, annonces);
    }
    if (!seul) {
      return annulations + " annulations";
    }
    return (toutesIncertaines(concerts) ? "Annulation probable : " : "Annulation : ")
        + premier.artiste()
        + " — "
        + premier.salle();
  }

  // Un concert : où il a lieu ; plusieurs : le premier artiste et le nombre
  // des autres.
  private static String annonce(final List<ConcertNotif> concerts) {
    final ConcertNotif premier = concerts.getFirst();
    if (concerts.size() == UN_SEUL) {
      return premier.artiste() + " en concert à " + lieu(premier, ", ");
    }
    final int autres = concerts.size() - 1;
    return autres == UN_SEUL
        ? premier.artiste() + " et 1 autre concert viennent d'être annoncés"
        : premier.artiste() + " et " + autres + " autres concerts viennent d'être annoncés";
  }

  // Ce que les concerts du message ont en commun avec les choix du destinataire.
  private static String suivis(final List<ConcertNotif> concerts) {
    final boolean salles = concerts.stream().anyMatch(c -> SOURCE_SALLE.equals(c.source()));
    final boolean artistes = concerts.stream().anyMatch(c -> !SOURCE_SALLE.equals(c.source()));
    if (salles && artistes) {
      return "de vos artistes et de vos salles suivis";
    }
    return salles ? "de vos salles suivies" : "de vos artistes suivis";
  }

  /**
   * @param concert concert du message
   * @return pourquoi le destinataire reçoit ce concert
   */
  /* package-private : appelé par les gabarits de digest (même package). */
  static String motif(final ConcertNotif concert) {
    Objects.requireNonNull(concert, "concert");
    return SOURCE_SALLE.equals(concert.source()) ? "salle suivie" : "artiste suivi";
  }

  /**
   * @param concert concert du message
   * @param separateur séparateur entre la salle et la ville
   * @return la salle, suivie de la ville quand elle est connue
   */
  /* package-private : appelé par les gabarits de digest (même package). */
  static String lieu(final ConcertNotif concert, final String separateur) {
    Objects.requireNonNull(concert, "concert");
    return concert.ville() == null
        ? concert.salle()
        : concert.salle() + separateur + concert.ville();
  }

  private static String resume(final int annulations, final int annonces) {
    return (annulations == UN_SEUL ? "1 annulation" : annulations + " annulations")
        + " et "
        + (annonces == UN_SEUL ? "1 nouveau concert" : annonces + " nouveaux concerts");
  }

  private static int nombreAnnulations(final List<ConcertNotif> concerts) {
    return (int) concerts.stream().filter(CompositionMessage::estAnnulation).count();
  }

  private static boolean toutesIncertaines(final List<ConcertNotif> concerts) {
    return concerts.stream().allMatch(c -> StatutNotification.ANNULE_INCERTAIN.equals(c.statut()));
  }

  /**
   * Libellé court d'un concert à signaler dans un digest : son statut, puis la
   * date à confirmer d'un pass de plusieurs jours.
   * @param concert concert du digest
   * @return le libellé, ou une chaîne vide
   */
  /* package-private : appelé par les gabarits de digest (même package). */
  static String etiquette(final NotificationDigestService.ConcertNotif concert) {
    final String statut = etiquetteStatut(concert.statut());
    if (!concert.dateAConfirmer()) {
      return statut;
    }
    return statut.isEmpty()
        ? ETIQUETTE_DATE_A_CONFIRMER
        : statut + " · " + ETIQUETTE_DATE_A_CONFIRMER;
  }

  /**
   * Libellé court d'un statut à signaler dans un digest, ou une chaîne vide
   * quand le statut n'a rien de notable.
   * @param statut statut de vente du concert, peut être {@code null}
   * @return le libellé, ou une chaîne vide
   */
  /* package-private : appelé par les gabarits de digest (même package). */
  static String etiquetteStatut(final String statut) {
    return switch (statut == null ? "" : statut) {
      case "presale" -> "Prévente";
      case "rescheduled" -> "Date reportée";
      case StatutNotification.ANNULE -> "Annulé";
      case StatutNotification.ANNULE_INCERTAIN -> "Annulation probable, à confirmer";
      default -> "";
    };
  }
}
