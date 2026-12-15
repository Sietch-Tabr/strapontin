/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.email;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * Tests unitaires pour {@link EmailServiceSecurite}.
 *
 * @since 3.2.5
 * @author Kwaite
 */
class EmailServiceSecuriteTest {

  @Test
  void envoyerIdentifiantOublie_contexteDisponible_envoieLIdentifiantALAdresse() {
    final EmailSender emailSender = mock(EmailSender.class);
    when(emailSender.obtenirContexte())
        .thenReturn(
            Optional.of(
                new EmailSender.ContexteEmail(
                    null, "Strapontin <noreply@strapontin.fr>", "https://app.fr")));
    final ArgumentCaptor<String> texte = ArgumentCaptor.forClass(String.class);

    new EmailServiceSecurite(emailSender).envoyerIdentifiantOublie("alice@exemple.fr", "alice.d");

    verify(emailSender)
        .envoyer(
            any(),
            eq("alice@exemple.fr"),
            anyString(),
            eq("Votre identifiant de connexion"),
            anyString(),
            texte.capture());
    assertTrue(texte.getValue().contains("alice.d"));
    assertTrue(texte.getValue().contains("https://app.fr/login"));
  }

  @Test
  void envoyerIdentifiantOublie_sansCleResend_neEnvoieRien() {
    final EmailSender emailSender = mock(EmailSender.class);
    when(emailSender.obtenirContexte()).thenReturn(Optional.empty());

    new EmailServiceSecurite(emailSender).envoyerIdentifiantOublie("alice@exemple.fr", "alice.d");

    verify(emailSender, never())
        .envoyer(any(), anyString(), anyString(), anyString(), anyString(), anyString());
  }
}
