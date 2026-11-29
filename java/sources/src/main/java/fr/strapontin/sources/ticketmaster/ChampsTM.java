/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.ticketmaster;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Lecture tolérante des champs numériques d'une réponse Ticketmaster : un champ
 * absent ou illisible donne une valeur par défaut et un journal qui le nomme,
 * jamais une erreur qui ferait perdre toute la page.
 * @since 3.2.2
 * @author Kwaite
 */
final class ChampsTM {

  private static final Logger LOG = LoggerFactory.getLogger(ChampsTM.class);

  private ChampsTM() {}

  /**
   * Lit un entier dans les informations de pagination d'une réponse.
   * @param page objet {@code page} de la réponse, ou null
   * @param champ nom du champ lu
   * @param defaut valeur rendue si le champ est absent ou illisible
   * @return la valeur du champ, sinon la valeur par défaut
   */
  /* package-private : appelé par les clients Ticketmaster (même package). */
  static int entier(final Map<String, Object> page, final String champ, final int defaut) {
    if (page == null) {
      return defaut;
    }
    if (page.get(champ) instanceof Number nombre) {
      return nombre.intValue();
    }
    LOG.warn("Ticketmaster : champ page.{} absent ou illisible, {} retenu", champ, defaut);
    return defaut;
  }

  /**
   * Lit un entier dans un en-tête HTTP de quota.
   * @param valeur valeur de l'en-tête, ou null
   * @param entete nom de l'en-tête lu
   * @return la valeur lue, 0 si l'en-tête est absent ou illisible
   */
  /* package-private : appelé par les clients Ticketmaster (même package). */
  static long entete(final String valeur, final String entete) {
    if (valeur == null) {
      return 0;
    }
    try {
      return Long.parseLong(valeur.strip());
    } catch (NumberFormatException _) {
      LOG.warn("Ticketmaster : en-tête {} illisible, 0 retenu", entete);
      return 0;
    }
  }
}
