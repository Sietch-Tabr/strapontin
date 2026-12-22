/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import fr.strapontin.web.email.EmailServiceSecurite;
import java.util.Objects;
import org.springframework.stereotype.Service;

/**
 * Envoi de l'identifiant de connexion à l'adresse du compte.
 * @since 3.2.5
 * @author Kwaite
 */
@Service
public class IdentifiantOublieService {

  private final VerificationRepository verificationRepository;
  private final EmailServiceSecurite emailServiceSecurite;

  /**
   * @param verificationRepository lecture de l'identifiant d'un compte
   * @param emailServiceSecurite envoi de l'e-mail
   */
  public IdentifiantOublieService(
      final VerificationRepository verificationRepository,
      final EmailServiceSecurite emailServiceSecurite) {
    this.verificationRepository = verificationRepository;
    this.emailServiceSecurite = emailServiceSecurite;
  }

  /**
   * @return {@code true} si le quota d'envoi empêche tout e-mail
   */
  public boolean envoiImpossible() {
    return emailServiceSecurite.quotaEpuise();
  }

  /**
   * Envoie son identifiant au compte de cette adresse ; sans compte, ne fait
   * rien.
   * @param email adresse déjà normalisée (minuscules)
   */
  public void envoyer(final String email) {
    Objects.requireNonNull(email, "email");
    verificationRepository
        .identifiantPourEmail(email)
        .ifPresent(
            identifiant -> emailServiceSecurite.envoyerIdentifiantOublie(email, identifiant));
  }
}
