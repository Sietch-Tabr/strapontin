/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.http;

import java.util.List;
import java.util.Map;
import org.springframework.core.ParameterizedTypeReference;
import tools.jackson.core.type.TypeReference;

/**
 * Types génériques des réponses JSON d'API externes, pour une désérialisation
 * typée sans cast non vérifié.
 * @since 3.2.2
 * @author Kwaite
 */
// Classe de constantes : aucun comportement à porter.
@SuppressWarnings("PMD.DataClass")
public final class TypesJson {

  /** Objet JSON lu par un {@code RestClient}. */
  public static final ParameterizedTypeReference<Map<String, Object>> TABLE =
      new ParameterizedTypeReference<>() {};

  /** Tableau d'objets JSON lu par un {@code RestClient}. */
  public static final ParameterizedTypeReference<List<Map<String, Object>>> LISTE =
      new ParameterizedTypeReference<>() {};

  /** Objet JSON lu par Jackson. */
  public static final TypeReference<Map<String, Object>> TABLE_JACKSON = new TypeReference<>() {};

  /** Tableau d'objets JSON lu par Jackson. */
  public static final TypeReference<List<Map<String, Object>>> LISTE_JACKSON =
      new TypeReference<>() {};

  private TypesJson() {}
}
