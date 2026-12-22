/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.enrichissement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import fr.strapontin.sources.http.IdentiteHttp;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Tests unitaires de {@link ClientSparqlWikidata#echapperLitteral} — échappement des littéraux
 * insérés dans une requête SPARQL construite par concaténation — et de {@link
 * ClientSparqlWikidata#executer} — retry sur erreurs transitoires (502, content-type inattendu).
 */
class ClientSparqlWikidataTest {

  private static final IdentiteHttp IDENTITE =
      new IdentiteHttp("test", "https://exemple.test/projet", () -> "");

  @Test
  void echapperLitteral_chaineSansCaractereSpecial_retourneInchangee() {
    assertEquals("Radiohead", ClientSparqlWikidata.echapperLitteral("Radiohead"));
  }

  @Test
  void echapperLitteral_guillemet_echappe() {
    assertEquals("Le \\\"Vrai\\\" Nom", ClientSparqlWikidata.echapperLitteral("Le \"Vrai\" Nom"));
  }

  @Test
  void echapperLitteral_antislash_echappe() {
    assertEquals("a\\\\b", ClientSparqlWikidata.echapperLitteral("a\\b"));
  }

  @Test
  void echapperLitteral_antislashAvantGuillemet_ordreCorrect() {
    // L'antislash doit être échappé avant le guillemet, sinon le \" produit par l'échappement
    // du guillemet serait lui-même ré-échappé.
    assertEquals("a\\\\\\\"b", ClientSparqlWikidata.echapperLitteral("a\\\"b"));
  }

  @Test
  void echapperLitteral_sautDeLigne_echappe() {
    assertEquals("ligne1\\nligne2", ClientSparqlWikidata.echapperLitteral("ligne1\nligne2"));
  }

  @Test
  void echapperLitteral_retourChariot_echappe() {
    assertEquals("a\\rb", ClientSparqlWikidata.echapperLitteral("a\rb"));
  }

  // nginx en amont de l'endpoint SPARQL renvoie parfois un 502 transitoire, constaté en
  // production — un simple retry le résout la plupart du temps.
  @Test
  void executer_502BadGateway_retentePuisReussit() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    final RestClient restClient = builder.build();

    serveur
        .expect(requestTo(ClientSparqlWikidata.BASE_URL))
        .andRespond(withStatus(HttpStatus.BAD_GATEWAY));
    serveur
        .expect(requestTo(ClientSparqlWikidata.BASE_URL))
        .andRespond(
            withSuccess(
                "{\"head\":{\"vars\":[]},\"results\":{\"bindings\":[]}}",
                MediaType.parseMediaType("application/sparql-results+json")));

    final ClientSparqlWikidata client = new ClientSparqlWikidata(restClient, IDENTITE);
    final var resultat = client.executer("SELECT * WHERE {}");

    assertNotNull(resultat);
    serveur.verify();
  }

  /**
   * constaté en production : une réponse content-type application/octet-stream au lieu de
   * application/sparql-results+json (proxy intermédiaire) fait échouer la désérialisation
   * Jackson sans que la requête SPARQL elle-même soit en cause — un retry la résout.
   */
  @Test
  void executer_contentTypeInattendu_retentePuisReussit() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    final RestClient restClient = builder.build();

    serveur
        .expect(requestTo(ClientSparqlWikidata.BASE_URL))
        .andRespond(
            withStatus(HttpStatus.OK)
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body("{\"head\":{\"vars\":[]},\"results\":{\"bindings\":[]}}"));
    serveur
        .expect(requestTo(ClientSparqlWikidata.BASE_URL))
        .andRespond(
            withSuccess(
                "{\"head\":{\"vars\":[]},\"results\":{\"bindings\":[]}}",
                MediaType.parseMediaType("application/sparql-results+json")));

    final ClientSparqlWikidata client = new ClientSparqlWikidata(restClient, IDENTITE);
    final var resultat = client.executer("SELECT * WHERE {}");

    assertNotNull(resultat);
    serveur.verify();
  }

  @Test
  void executer_502Persistant_abandonneApresRetriesEtRetourneMapVide() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    final RestClient restClient = builder.build();

    for (int i = 0; i < 3; i++) {
      serveur
          .expect(requestTo(ClientSparqlWikidata.BASE_URL))
          .andRespond(withStatus(HttpStatus.BAD_GATEWAY));
    }

    final ClientSparqlWikidata client = new ClientSparqlWikidata(restClient, IDENTITE);
    final var resultat = client.executer("SELECT * WHERE {}");

    assertTrue(resultat.isEmpty());
    serveur.verify();
  }

  @Test
  void consommationRecente_apresDeuxRequetes_compteLesRequetesDeLaDerniereMinute() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    final String reponse = "{\"head\":{\"vars\":[]},\"results\":{\"bindings\":[]}}";
    for (int i = 0; i < 2; i++) {
      serveur
          .expect(requestTo(ClientSparqlWikidata.BASE_URL))
          .andRespond(
              withSuccess(reponse, MediaType.parseMediaType("application/sparql-results+json")));
    }
    final ClientSparqlWikidata client = new ClientSparqlWikidata(builder.build(), IDENTITE);

    client.executer("SELECT * WHERE {}");
    client.executer("SELECT * WHERE {}");

    assertTrue(client.consommationRecente().startsWith("2 requête(s), "));
  }

  @Test
  void rechercherEntites_reponseAvecCandidats_retourneLesIdentifiantsDansLOrdre() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    serveur
        .expect(requestTo(org.hamcrest.Matchers.containsString("action=wbsearchentities")))
        .andRespond(
            withSuccess(
                "{\"search\":[{\"id\":\"Q810700\"},{\"id\":\"Q4868519\"},{\"id\":\"pas-un-q\"}]}",
                MediaType.APPLICATION_JSON));
    final ClientSparqlWikidata client = new ClientSparqlWikidata(builder.build(), IDENTITE);

    assertEquals(List.of("Q810700", "Q4868519"), client.rechercherEntites("Bataclan", 20));
    assertEquals(0, client.preleverBilan().appels());
    serveur.verify();
  }

  @Test
  void rechercherEntites_aucunResultat_compteUneReponseVide() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    serveur
        .expect(requestTo(org.hamcrest.Matchers.containsString("www.wikidata.org/w/api.php")))
        .andRespond(withSuccess("{\"search\":[]}", MediaType.APPLICATION_JSON));
    final ClientSparqlWikidata client = new ClientSparqlWikidata(builder.build(), IDENTITE);

    assertTrue(client.rechercherEntites("Introuvable", 20).isEmpty());

    final var bilan = client.preleverBilan();
    assertEquals(1, bilan.appels());
    assertEquals(1, bilan.reponsesVides());
    assertEquals(0, bilan.erreursHttp());
  }

  @Test
  void rechercherEntites_serviceEnPanne_compteUneErreurSansLever() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    serveur
        .expect(requestTo(org.hamcrest.Matchers.containsString("www.wikidata.org/w/api.php")))
        .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
    final ClientSparqlWikidata client = new ClientSparqlWikidata(builder.build(), IDENTITE);

    assertTrue(client.rechercherEntites("Bataclan", 20).isEmpty());

    final var bilan = client.preleverBilan();
    assertEquals(1, bilan.appels());
    assertEquals(1, bilan.erreursHttp());
  }

  @Test
  void valeursCandidats_deuxCandidats_donneUnRangParCandidat() {
    assertEquals(
        "VALUES (?item ?num) { (wd:Q1 1) (wd:Q2 2) }",
        RechercheEntitesWikidata.valeursCandidats(List.of("Q1", "Q2")));
  }

  @Test
  void parserCoordonnees_pointEnMajusculesDeQLever_estLu() {
    final double[] coordonnees =
        ClientSparqlWikidata.parserCoordonnees("POINT(2.370833 48.863056)");

    assertEquals(2.370833, coordonnees[0]);
    assertEquals(48.863056, coordonnees[1]);
  }

  @Test
  void parserCoordonnees_pointDeBlazegraph_resteLu() {
    final double[] coordonnees = ClientSparqlWikidata.parserCoordonnees("Point(2.37 48.86)");

    assertEquals(2.37, coordonnees[0]);
  }

  @Test
  void motifCommune_motifSparql_suitUnSeulNiveauDAncetre() {
    assertTrue(ClientSparqlWikidata.MOTIF_COMMUNE.contains("?parent wdt:P131 ?communeAncetre"));
    assertTrue(!ClientSparqlWikidata.MOTIF_COMMUNE.contains("wdt:P131/wdt:P131?"));
  }

  @Test
  void extraireRetryAfterMs_delaiDemesure_estBorne() {
    final org.springframework.http.HttpHeaders entetes = new org.springframework.http.HttpHeaders();
    entetes.add("Retry-After", "86400");

    org.junit.jupiter.api.Assertions.assertEquals(
        java.util.Optional.of(120_000L), ClientSparqlWikidata.extraireRetryAfterMs(entetes));
  }
}
