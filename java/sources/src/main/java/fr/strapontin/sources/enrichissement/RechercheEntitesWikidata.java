/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.enrichissement;

import fr.strapontin.core.CompteurBilanFetch;
import fr.strapontin.core.JsonExterne;
import fr.strapontin.core.Normalisation;
import fr.strapontin.sources.http.IdentiteHttp;
import fr.strapontin.sources.http.TypesJson;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Candidats d'une découverte par nom, par la recherche d'entités de l'API
 * Action de Wikidata : équivalent de {@code wikibase:mwapi}, que QLever ne gère
 * pas. Hors cadencement SPARQL (service distinct) ; seules une panne et une
 * recherche sans résultat comptent au bilan du client.
 * @since 3.2.2
 * @author Kwaite
 */
final class RechercheEntitesWikidata {

  private static final Logger LOG = LoggerFactory.getLogger(RechercheEntitesWikidata.class);
  private static final String URL_API = "https://www.wikidata.org/w/api.php";

  private final RestClient restClient;
  private final IdentiteHttp identite;
  private final CompteurBilanFetch compteurBilan;

  /* package-private : instancié par ClientSparqlWikidata (même package). */
  RechercheEntitesWikidata(
      final RestClient restClient,
      final IdentiteHttp identite,
      final CompteurBilanFetch compteurBilan) {
    this.restClient = restClient;
    this.identite = identite;
    this.compteurBilan = compteurBilan;
  }

  /**
   * Cherche les candidats d'un nom, dans l'ordre de pertinence.
   * @param nom nom recherché
   * @param limite nombre maximal de candidats
   * @return identifiants Q des candidats, vide en cas de panne ou sans résultat
   */
  /* package-private : appelé par ClientSparqlWikidata (même package). */
  List<String> rechercher(final String nom, final int limite) {
    return rechercher(nom, limite, _ -> true);
  }

  /**
   * @return les seuls candidats dont le libellé ou l'alias trouvé est le nom cherché
   */
  /* package-private : appelé par ClientSparqlWikidata (même package). */
  List<String> rechercherNommes(final String nom, final int limite) {
    final String attendu = Normalisation.normaliserTexte(nom);
    return rechercher(nom, limite, entite -> porteLeNom(entite, attendu));
  }

  // Une réponse sans libellé ni alias ne permet pas d'écarter le candidat.
  private static boolean porteLeNom(final Map<String, Object> entite, final String attendu) {
    final Object libelle = entite.get("label");
    final Object alias =
        entite.get("match") instanceof Map<?, ?> trouve ? trouve.get("text") : null;
    return libelle == null && alias == null
        || libelle instanceof String texte && attendu.equals(Normalisation.normaliserTexte(texte))
        || alias instanceof String autre && attendu.equals(Normalisation.normaliserTexte(autre));
  }

  // Frontière d'une API externe : repli journalisé, cycle non interrompu.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private List<String> rechercher(
      final String nom, final int limite, final Predicate<Map<String, Object>> retenu) {
    try {
      final Map<String, Object> reponse =
          restClient
              .get()
              .uri(
                  UriComponentsBuilder.fromUriString(URL_API)
                      .queryParam("action", "wbsearchentities")
                      .queryParam("search", nom)
                      .queryParam("language", "fr")
                      .queryParam("uselang", "fr")
                      .queryParam("type", "item")
                      .queryParam("limit", limite)
                      .queryParam("format", "json")
                      .build()
                      .encode()
                      .toUri())
              .header("User-Agent", identite.userAgent())
              .retrieve()
              .body(TypesJson.TABLE);
      // Wikidata annonce ses pannes passagères dans le corps d'une réponse 200.
      if (reponse != null && reponse.get("error") instanceof Map<?, ?> erreur) {
        return enEchec("erreur annoncée " + erreur.get("code"));
      }
      final List<Map<String, Object>> trouves =
          reponse != null && reponse.get("search") instanceof List<?> liste
              ? JsonExterne.listeOuNull(liste)
              : List.of();
      final List<String> qIds =
          trouves.stream()
              .filter(retenu)
              .map(entite -> (String) entite.get("id"))
              .filter(ClientSparqlWikidata::estQIdValide)
              .toList();
      if (qIds.isEmpty()) {
        compteurBilan.enregistrerAppel();
        compteurBilan.enregistrerReponseVide();
      }
      return qIds;
    } catch (RuntimeException e) {
      return enEchec(e.getMessage());
    }
  }

  private List<String> enEchec(final String motif) {
    compteurBilan.enregistrerAppel();
    compteurBilan.enregistrerErreur();
    LOG.warn("Wikidata recherche d'entités erreur : {}", motif);
    return List.of();
  }

  /**
   * Clause {@code VALUES} des candidats, avec leur rang de pertinence.
   * @param qIds identifiants Q des candidats, du plus au moins pertinent
   * @return clause à insérer dans une requête
   */
  /* package-private : appelé par les sources de découverte (même package). */
  static String valeursCandidats(final List<String> qIds) {
    final StringBuilder valeurs = new StringBuilder("VALUES (?item ?num) {");
    for (int rang = 0; rang < qIds.size(); rang++) {
      valeurs.append(" (wd:").append(qIds.get(rang)).append(' ').append(rang + 1).append(')');
    }
    return valeurs.append(" }").toString();
  }
}
