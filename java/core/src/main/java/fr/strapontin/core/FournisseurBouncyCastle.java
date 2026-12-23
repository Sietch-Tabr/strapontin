/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.core;

import java.security.Security;
import org.bouncycastle.jce.provider.BouncyCastleProvider;

/**
 * Enregistrement du fournisseur cryptographique BouncyCastle ({@code "BC"}),
 * appelé au démarrage par les composants qui envoient des notifications push.
 * @since 3.0.3
 * @author Kwaite
 */
public final class FournisseurBouncyCastle {

  private FournisseurBouncyCastle() {}

  /**
   * Enregistre BouncyCastle s'il ne l'est pas déjà : {@link Security#addProvider}
   * ignore un fournisseur du même nom déjà installé, l'appel est idempotent.
   */
  public static void garantir() {
    if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
      Security.addProvider(new BouncyCastleProvider());
    }
  }
}
