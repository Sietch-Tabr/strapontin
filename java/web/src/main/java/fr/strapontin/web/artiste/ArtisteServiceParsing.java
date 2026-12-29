/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.artiste;

import fr.strapontin.core.JsonExterne;
import fr.strapontin.core.Normalisation;
import fr.strapontin.sources.http.TypesJson;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * Analyse des réponses JSON brutes Wikidata/Deezer Search en suggestions
 * d'artiste — extrait d'{@link ArtisteService} (limite 500 lignes), pure
 * analyse sans état ni appel réseau (les méthodes d'appel restent sur
 * {@link ArtisteService} pour leur substitution {@code Mockito.spy} en test).
 * @since 2.9.1
 * @author Kwaite
 */
final class ArtisteServiceParsing {

  private static final Logger LOG = LoggerFactory.getLogger(ArtisteServiceParsing.class);

  // Mots-clés (description Wikidata, fr/en) distinguant un artiste musical ou
  // un humoriste des homonymes non pertinents pour l'autocomplete.
  private static final Pattern MOTS_CLES_ARTISTE =
      Pattern.compile(
          "chanteur|chanteuse|musicien|musicienne|rappeur|rappeuse|compositeur|compositrice"
              + "|groupe|humoriste|dj\\b"
              + "|singer|rapper|musician|band|composer|songwriter|comedian|humorist",
          Pattern.CASE_INSENSITIVE);

  private ArtisteServiceParsing() {}

  /**
   * Wikidata annonce ses pannes passagères dans le corps d'une réponse 200.
   * @param objectMapper lecteur JSON
   * @param json corps de la réponse
   * @return {@code true} si le corps porte une erreur au lieu de résultats
   */
  /* package-private : appelé par ArtisteService (même package). */
  static boolean annonceUneErreur(final ObjectMapper objectMapper, final String json) {
    try {
      return codeErreur(objectMapper.readValue(json, TypesJson.TABLE_JACKSON)) != null;
    } catch (JacksonException _) {
      return false;
    }
  }

  private static Object codeErreur(final Map<String, Object> racine) {
    return racine.get("error") instanceof Map<?, ?> erreur ? erreur.get("code") : null;
  }

  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  /* package-private : appelé par ArtisteService (même package). */
  // Frontière : l'échec est journalisé et l'appelant reçoit un repli.
  static List<SuggestionArtiste> parseWikidataResultats(
      final ObjectMapper objectMapper, final String json) {
    final List<SuggestionArtiste> resultats = new ArrayList<>();
    try {
      final Map<String, Object> root = objectMapper.readValue(json, TypesJson.TABLE_JACKSON);
      final List<Map<String, Object>> search = JsonExterne.listeOuNull(root.get("search"));
      if (search == null) {
        LOG.warn("Wikidata Search sans résultat lisible, erreur annoncée : {}", codeErreur(root));
        return resultats;
      }

      for (final Map<String, Object> item : search) {
        final String label = (String) item.get("label");
        final String id = (String) item.get("id");
        if (label == null || label.isBlank() || id == null) {
          continue;
        }
        final String description = (String) item.get("description");
        // Description absente : ni confirmé ni exclu, on garde le résultat
        // (simple suggestion, l'utilisateur décide au clic).
        if (description != null && !MOTS_CLES_ARTISTE.matcher(description).find()) {
          continue;
        }
        resultats.add(new SuggestionArtiste(label, "wikidata", description, id));
      }
    } catch (Exception _) {
      LOG.warn("Wikidata Search parsing JSON échoué");
    }
    return resultats;
  }

  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  /* package-private : appelé par ArtisteService (même package). */
  // Frontière : l'échec est journalisé et l'appelant reçoit un repli.
  static List<SuggestionArtiste> parseDeezerResultats(
      final ObjectMapper objectMapper, final String json) {
    try {
      final Map<String, Object> root = objectMapper.readValue(json, TypesJson.TABLE_JACKSON);
      final List<Map<String, Object>> data = JsonExterne.listeOuNull(root.get("data"));
      if (data == null) {
        return new ArrayList<>();
      }
      // Deux fiches de même nom : la plus populaire, vue en premier, est
      // gardée.
      final Map<String, Map<String, Object>> parNom =
          data.stream()
              .filter(a -> a.get("name") instanceof String nom && !nom.isBlank())
              .sorted(Comparator.comparingInt(ArtisteServiceParsing::nombreDeFans).reversed())
              .collect(
                  Collectors.toMap(
                      a -> (String) a.get("name"),
                      Function.identity(),
                      (premier, _) -> premier,
                      LinkedHashMap::new));
      return parNom.values().stream()
          .map(a ->
              new SuggestionArtiste((String) a.get("name"), "deezer", null, null, nombreDeFans(a)))
          .collect(Collectors.toCollection(ArrayList::new));
    } catch (Exception e) {
      LOG.warn("Deezer parsing JSON échoué", e);
      return new ArrayList<>();
    }
  }

  // Un nb_fan nul ou absent compte pour 0.
  private static int nombreDeFans(final Map<String, Object> artiste) {
    return artiste.get("nb_fan") instanceof Number nombre ? nombre.intValue() : 0;
  }

  /* package-private : appelé par ArtisteService (même package). */
  static String compacter(final String nom) {
    return Normalisation.normaliserTexte(nom).replace(" ", "");
  }

  /* package-private : appelé par ArtisteService (même package). */
  static void ajouterSuggestionsInedites(
      final List<SuggestionArtiste> cible,
      final Set<String> nomsDejaPresents,
      final List<SuggestionArtiste> source) {
    for (final SuggestionArtiste r : source) {
      final String norm = compacter(r.nom());
      if (!nomsDejaPresents.contains(norm)) {
        cible.add(r);
        nomsDejaPresents.add(norm);
      }
    }
  }

  /* package-private : appelé par ArtisteService (même package). */
  static boolean elementPorteLeNom(
      final ObjectMapper objectMapper,
      final String json,
      final String wikidataId,
      final String nom) {
    final Map<String, Object> entities =
        JsonExterne.tableOuNull(
            objectMapper.readValue(json, TypesJson.TABLE_JACKSON).get("entities"));
    final Map<String, Object> entite =
        entities == null ? null : JsonExterne.tableOuNull(entities.get(wikidataId));
    if (entite == null) {
      return false;
    }
    final String attendu = Normalisation.normaliserTexte(nom);
    return libelles(entite)
        .map(Normalisation::normaliserTexte)
        .anyMatch(libelle -> !libelle.isEmpty() && libelle.equals(attendu));
  }

  private static Stream<String> libelles(final Map<String, Object> entite) {
    final Map<String, Object> labels = JsonExterne.tableOuNull(entite.get("labels"));
    final Map<String, Object> alias = JsonExterne.tableOuNull(entite.get("aliases"));
    final Stream<Object> principaux = labels == null ? Stream.empty() : labels.values().stream();
    final Stream<Object> secondaires =
        alias == null
            ? Stream.empty()
            : alias.values().stream()
                .flatMap(
                    valeurs -> Objects.requireNonNull(JsonExterne.listeOuNull(valeurs)).stream());
    return Stream.concat(principaux, secondaires)
        .map(JsonExterne::tableOuNull)
        .filter(Objects::nonNull)
        .map(valeur -> (String) valeur.get("value"))
        .filter(Objects::nonNull);
  }
}
