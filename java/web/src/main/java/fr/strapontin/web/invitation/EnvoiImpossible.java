/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.invitation;

import fr.strapontin.web.ErreurMetier;
import fr.strapontin.web.email.EmailService;
import java.io.Serial;

/**
 * E-mail non parti : la transaction est annulée, contrairement aux autres refus métier.
 *
 * @since 3.2.7
 * @author Kwaite
 */
class EnvoiImpossible extends ErreurMetier {

  @Serial private static final long serialVersionUID = 1L;

  /* package-private : levée par InvitationUtilisateurService (même package). */
  EnvoiImpossible() {
    super(EmailService.MESSAGE_ENVOI_INDISPONIBLE, 503);
  }
}
