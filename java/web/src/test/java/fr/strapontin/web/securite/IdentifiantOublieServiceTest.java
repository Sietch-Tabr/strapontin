/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fr.strapontin.web.email.EmailServiceSecurite;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Tests unitaires pour {@link IdentifiantOublieService}.
 *
 * @since 3.2.5
 * @author Kwaite
 */
class IdentifiantOublieServiceTest {

  private VerificationRepository verificationRepository;
  private EmailServiceSecurite emailServiceSecurite;
  private IdentifiantOublieService service;

  @BeforeEach
  void setUp() {
    verificationRepository = mock(VerificationRepository.class);
    emailServiceSecurite = mock(EmailServiceSecurite.class);
    service = new IdentifiantOublieService(verificationRepository, emailServiceSecurite);
  }

  @Test
  void envoyer_compteConnu_envoieLIdentifiantALAdresse() {
    when(verificationRepository.identifiantPourEmail("alice@test.fr"))
        .thenReturn(Optional.of("alice"));

    service.envoyer("alice@test.fr");

    verify(emailServiceSecurite).envoyerIdentifiantOublie("alice@test.fr", "alice");
  }

  @Test
  void envoyer_adresseInconnue_neEnvoieRien() {
    when(verificationRepository.identifiantPourEmail("inconnu@test.fr"))
        .thenReturn(Optional.empty());

    service.envoyer("inconnu@test.fr");

    verify(emailServiceSecurite, never())
        .envoyerIdentifiantOublie(
            org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
  }
}
