/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.email;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * Tests unitaires pour {@link EmailServiceAdmin}.
 *
 * @since 3.2.3
 * @author Kwaite
 */
class EmailServiceAdminTest {

  @Test
  void envoyerPreavisRevocationAdmin_dateDeRevocation_construitLeSujetEtLeTexteAvecLaDate() {
    final EmailSender emailSender = mock(EmailSender.class);
    final EmailSender.ContexteEmail contexte =
        new EmailSender.ContexteEmail(null, "expediteur@exemple.fr", "https://exemple.fr");
    when(emailSender.obtenirContexte()).thenReturn(Optional.of(contexte));

    new EmailServiceAdmin(emailSender)
        .envoyerPreavisRevocationAdmin("admin@exemple.fr", "12 décembre 2026");

    final ArgumentCaptor<String> sujet = ArgumentCaptor.forClass(String.class);
    final ArgumentCaptor<String> texte = ArgumentCaptor.forClass(String.class);
    verify(emailSender)
        .envoyer(
            eq(contexte), eq("admin@exemple.fr"), any(), sujet.capture(), any(), texte.capture());
    assertTrue(sujet.getValue().contains("12 décembre 2026"), sujet.getValue());
    assertTrue(texte.getValue().contains("sera supprimé le 12 décembre 2026."), texte.getValue());
    assertFalse(texte.getValue().contains("%s"), texte.getValue());
  }
}
