/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.core;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import javax.crypto.KeyGenerator;
import javax.crypto.Mac;
import javax.crypto.SecretKey;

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

  // Propre au processus : sans elle, un mot de passe se retrouverait par essai.
  private static final SecretKey CLE_PROCESSUS = engendrerCle();

  private EmpreinteJournal() {}

  /**
   * Empreinte d'une saisie qui peut être un mot de passe : comparable d'une
   * ligne à l'autre jusqu'au redémarrage, introuvable par essai.
   * @param valeur saisie à journaliser, éventuellement nulle
   * @return 16 caractères hexadécimaux, ou {@code absente} si la valeur est nulle
   */
  public static String empreinteSecreteDe(final String valeur) {
    if (valeur == null) {
      return ABSENTE;
    }
    try {
      final Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(CLE_PROCESSUS);
      return HexFormat.of()
          .formatHex(mac.doFinal(valeur.getBytes(StandardCharsets.UTF_8)), 0, OCTETS_CONSERVES);
    } catch (NoSuchAlgorithmException | InvalidKeyException e) {
      throw new IllegalStateException("HMAC-SHA256 indisponible", e);
    }
  }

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

  private static SecretKey engendrerCle() {
    try {
      return KeyGenerator.getInstance("HmacSHA256").generateKey();
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("HMAC-SHA256 indisponible", e);
    }
  }
}
