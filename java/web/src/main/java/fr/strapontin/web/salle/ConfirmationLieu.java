/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.salle;

import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * Contrôle un identifiant de lieu reçu du client avant son rattachement à une
 * salle partagée entre les comptes.
 *
 * @since 3.2.8
 * @author Kwaite
 */
@Component
class ConfirmationLieu {

  private final SalleRepository salleRepository;
  private final SalleRechercheTicketmasterService rechercheTicketmaster;

  /* package-private : instancié par Spring. */
  ConfirmationLieu(
      final SalleRepository salleRepository,
      final SalleRechercheTicketmasterService rechercheTicketmaster) {
    this.salleRepository = salleRepository;
    this.rechercheTicketmaster = rechercheTicketmaster;
  }

  /**
   * Retient un lieu déjà rattaché, ou que la recherche Ticketmaster rejouée par
   * le serveur propose sous ce nom.
   *
   * @param nom nom de la salle ajoutée
   * @param tmVenueId identifiant de lieu fourni, ou {@code null}
   * @return l'identifiant s'il est confirmé, {@code null} sinon
   */
  /* package-private : appelé par SalleController (même package). */
  String lieuConfirme(final String nom, final String tmVenueId) {
    Objects.requireNonNull(nom, "nom");
    if (tmVenueId == null || salleRepository.trouverParIdentifiants(tmVenueId, null) != null) {
      return tmVenueId;
    }
    final boolean propose =
        rechercheTicketmaster.rechercher(nom).stream()
            .anyMatch(resultat -> tmVenueId.equals(resultat.tmVenueId()));
    return propose ? tmVenueId : null;
  }
}
