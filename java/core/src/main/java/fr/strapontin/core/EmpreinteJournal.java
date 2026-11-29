/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.core;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Empreinte d'une valeur personnelle (adresse e-mail, identifiant) pour un
 * journal : SHA-256 tronqué à 64 bits, qui ne confond pas deux valeurs
 * distinctes en pratique, contrairement à {@code String.hashCode()} (32 bits).
 * Elle n'est pas un pseudonyme : une valeur connue se retrouve par essai.
 * @since 3.2.2
 * @author Kwaite
 */
public final class EmpreinteJournal {

  private static final int OCTETS_CONSERVES = 8;
  private static final String ABSENTE = "absente";

  private EmpreinteJournal() {}

  /**
   * Calcule l'empreinte d'une valeur.
   * @param valeur valeur à journaliser, éventuellement nulle
   * @return 16 caractères hexadécimaux, ou {@code absente} si la valeur est nulle
   */
  public static String empreinteDe(final String valeur) {
    if (valeur == null) {
      return ABSENTE;
    }
    try {
      final byte[] condensat =
          MessageDigest.getInstance("SHA-256").digest(valeur.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(condensat, 0, OCTETS_CONSERVES);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 indisponible", e);
    }
  }
}
