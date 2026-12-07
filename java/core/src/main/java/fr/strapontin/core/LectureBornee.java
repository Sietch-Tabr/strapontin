/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/**
 * Lecture d'une réponse externe avec une taille maximale : un serveur tiers
 * ne peut pas remplir la mémoire en renvoyant un corps démesuré.
 * @since 3.2.3
 * @author Kwaite
 */
public final class LectureBornee {

  /** Plafond des réponses JSON des API externes (recherche, releases), en octets. */
  public static final int MAX_JSON = 2 * 1024 * 1024;

  /** Plafond des pages HTML des sites de salles, en octets. */
  public static final int MAX_PAGE = 5 * 1024 * 1024;

  private LectureBornee() {}

  /**
   * Lit un flux en UTF-8 jusqu'à une taille maximale.
   * @param flux flux de la réponse, éventuellement nul
   * @param maxOctets taille maximale acceptée
   * @return le texte lu, ou une chaîne vide si le flux est nul
   * @throws IllegalStateException si le corps dépasse la taille maximale
   * @throws UncheckedIOException si la lecture échoue
   */
  public static String texte(final InputStream flux, final int maxOctets) {
    if (flux == null) {
      return "";
    }
    try (flux) {
      final byte[] lus = flux.readNBytes(maxOctets + 1);
      if (lus.length > maxOctets) {
        throw new IllegalStateException("Réponse externe supérieure à " + maxOctets + " octets.");
      }
      return new String(lus, StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
