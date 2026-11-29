/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.core;

import java.util.List;
import java.util.Map;

/**
 * Lecture typée d'une réponse JSON d'API externe désérialisée en {@code Map} et
 * {@code List} : le type est vérifié avant d'être restitué, et une valeur absente
 * ou d'un autre type est traitée comme absente ({@code null}) au lieu de lever une
 * {@code ClassCastException}. Seul point du code qui accepte ce cast non vérifié.
 * @since 3.2.2
 * @author Kwaite
 */
public final class JsonExterne {

  private JsonExterne() {}

  /**
   * Objet JSON d'une valeur désérialisée.
   * @param valeur valeur lue dans la réponse, éventuellement nulle
   * @return la table, ou {@code null} si la valeur est absente ou n'est pas un objet
   */
  // Null voulu : l'absence se distingue d'un objet vide.
  @SuppressWarnings({"unchecked", "PMD.ReturnEmptyCollectionRatherThanNull"})
  public static Map<String, Object> tableOuNull(final Object valeur) {
    return valeur instanceof Map<?, ?> table ? (Map<String, Object>) table : null;
  }

  /**
   * Tableau JSON d'objets d'une valeur désérialisée.
   * @param valeur valeur lue dans la réponse, éventuellement nulle
   * @return la liste, ou {@code null} si absente ou si ce n'est pas un tableau
   */
  // Null voulu : l'absence se distingue d'un tableau vide.
  @SuppressWarnings({"unchecked", "PMD.ReturnEmptyCollectionRatherThanNull"})
  public static List<Map<String, Object>> listeOuNull(final Object valeur) {
    return valeur instanceof List<?> liste ? (List<Map<String, Object>>) liste : null;
  }
}
