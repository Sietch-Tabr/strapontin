/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.enrichissement;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import fr.strapontin.core.BilanFetch;
import fr.strapontin.sources.enrichissement.ResolveurNomCanonique.ResultatResolution;
import fr.strapontin.sources.enrichissement.ResolveurNomCanonique.SourceResolution;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ResolveurNomCanoniqueTest {

  private static ResolveurNomCanonique resolveurAvecServeur(
      final MockRestServiceServer serveur, final RestClient restClient) {
    final Cache<String, ResultatResolution> cache = Caffeine.newBuilder().build();
    return new ResolveurNomCanonique(restClient, cache);
  }

  @Test
  void resultatResolution_getters_retournentValeursCorrectes() {
    final var resultat = new ResultatResolution("Daft Punk", SourceResolution.DEEZER);
    assertEquals("Daft Punk", resultat.nom());
    assertEquals(SourceResolution.DEEZER, resultat.source());
  }

  @Test
  void resoudreNomCanonique_resultatEnCache_retourneSansHttp() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    final RestClient restClient = builder.build();

    final Cache<String, ResultatResolution> cache = Caffeine.newBuilder().build();
    final var attendu = new ResultatResolution("Daft Punk", SourceResolution.DEEZER);
    cache.put("artiste:daft punk", attendu);

    final ResolveurNomCanonique resolveur = new ResolveurNomCanonique(restClient, cache);
    final ResultatResolution resultat = resolveur.resoudreNomCanonique("artiste", "daft punk");

    assertEquals("Daft Punk", resultat.nom());
    assertEquals(SourceResolution.DEEZER, resultat.source());
    serveur.verify();
  }

  @Test
  void resoudreNomCanonique_artiste_deezerCorrigeLeNom_retourneDeezer() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    final RestClient restClient = builder.build();

    serveur
        .expect(requestTo(org.hamcrest.Matchers.containsString("/search/artist")))
        .andRespond(
            withSuccess(
                """
                {"data":[{"name":"Daft Punk"}]}
                """,
                MediaType.APPLICATION_JSON));

    final ResolveurNomCanonique resolveur = resolveurAvecServeur(serveur, restClient);
    final ResultatResolution resultat = resolveur.resoudreNomCanonique("artiste", "daft punk");

    assertEquals("Daft Punk", resultat.nom());
    assertEquals(SourceResolution.DEEZER, resultat.source());
    serveur.verify();
  }

  @Test
  void resoudreNomCanonique_artisteAccentue_encodeLeNomUneSeuleFois() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    final RestClient restClient = builder.build();

    serveur
        .expect(requestTo(org.hamcrest.Matchers.containsString("q=Myl%C3%A8ne%20Farmer&")))
        .andRespond(
            withSuccess(
                """
                {"data":[{"name":"Mylène Farmer"}]}
                """,
                MediaType.APPLICATION_JSON));

    resolveurAvecServeur(serveur, restClient).resoudreNomCanonique("artiste", "Mylène Farmer");

    serveur.verify();
  }

  // Le Zèbre de Belleville : « Rose » devenait « ROSÉ », la chanteuse de BLACKPINK.
  @Test
  void resoudreNomCanonique_artisteHomonymeAuxAccentsPres_gardeLeNomDeLaBilletterie() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    final RestClient restClient = builder.build();
    serveur
        .expect(requestTo(org.hamcrest.Matchers.containsString("/search/artist")))
        .andRespond(
            withSuccess(
                """
                {"data":[{"name":"ROSÉ","nb_fan":9000000}]}
                """,
                MediaType.APPLICATION_JSON));

    final ResultatResolution resultat =
        resolveurAvecServeur(serveur, restClient).resoudreNomCanonique("artiste", "Rose");

    assertEquals("Rose", resultat.nom());
    assertEquals(SourceResolution.INCHANGE, resultat.source());
  }

  // « FLO » (27 216 fans) est loin derrière « Flö » (37 fans) dans le classement de pertinence :
  // la fenêtre doit l'atteindre, et le plus suivi des homonymes exacts l'emporte.
  @Test
  void resoudreNomCanonique_artiste_homonymeExactPlusSuiviHorsDesCinqPremiers_leRetient() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    final RestClient restClient = builder.build();

    serveur
        .expect(requestTo(org.hamcrest.Matchers.containsString("&limit=25")))
        .andRespond(
            withSuccess(
                """
                {"data":[{"name":"Flo & Robert","nb_fan":120},{"name":"Flo & Joan","nb_fan":80},
                {"name":"F.L.O","nb_fan":300},{"name":"F.l.o.","nb_fan":40},
                {"name":"Flö","nb_fan":37},{"name":"Flo Rida","nb_fan":9000},
                {"name":"Flora","nb_fan":500},{"name":"FLO","nb_fan":27216}]}
                """,
                MediaType.APPLICATION_JSON));

    final ResolveurNomCanonique resolveur = resolveurAvecServeur(serveur, restClient);
    final ResultatResolution resultat = resolveur.resoudreNomCanonique("artiste", "Flo");

    assertEquals("FLO", resultat.nom());
    serveur.verify();
  }

  @Test
  void resoudreNomCanonique_artiste_deezerAucunResultat_retourneInchange() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    final RestClient restClient = builder.build();

    serveur
        .expect(requestTo(org.hamcrest.Matchers.containsString("/search/artist")))
        .andRespond(
            withSuccess(
                """
                {"data":[]}
                """,
                MediaType.APPLICATION_JSON));

    final ResolveurNomCanonique resolveur = resolveurAvecServeur(serveur, restClient);
    final ResultatResolution resultat =
        resolveur.resoudreNomCanonique("artiste", "Artiste Inconnu");

    assertEquals("Artiste Inconnu", resultat.nom());
    assertEquals(SourceResolution.INCHANGE, resultat.source());
    serveur.verify();
  }

  @Test
  void resoudreNomCanonique_artiste_erreurDeezer_retourneInchange() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    final RestClient restClient = builder.build();

    serveur
        .expect(requestTo(org.hamcrest.Matchers.containsString("/search/artist")))
        .andRespond(withServerError());

    final ResolveurNomCanonique resolveur = resolveurAvecServeur(serveur, restClient);
    final ResultatResolution resultat = resolveur.resoudreNomCanonique("artiste", "Daft Punk");

    assertEquals("Daft Punk", resultat.nom());
    assertEquals(SourceResolution.INCHANGE, resultat.source());
    serveur.verify();
  }

  // Deezer répond ses erreurs en HTTP 200 : elles ne valent pas « inconnu ».
  @Test
  void resoudreNomCanonique_erreurEnHttp200_nEstPasMemorisee() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    final RestClient restClient = builder.build();

    serveur
        .expect(
            org.springframework.test.web.client.ExpectedCount.twice(),
            requestTo(org.hamcrest.Matchers.containsString("/search/artist")))
        .andRespond(
            withSuccess(
                "{\"error\":{\"code\":4}}", org.springframework.http.MediaType.APPLICATION_JSON));

    final ResolveurNomCanonique resolveur = resolveurAvecServeur(serveur, restClient);
    resolveur.resoudreNomCanonique("artiste", "Daft Punk");
    resolveur.resoudreNomCanonique("artiste", "Daft Punk");

    serveur.verify();
  }

  @Test
  void resoudreNomCanonique_artiste_plusieursCandidats_retientLePlusPopulaire() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    final RestClient restClient = builder.build();

    serveur
        .expect(requestTo(org.hamcrest.Matchers.containsString("/search/artist")))
        .andRespond(
            withSuccess(
                """
                {"data":[
                  {"name":"Young T.H.U.G.","nb_fan":323},
                  {"name":"Young Thug","nb_fan":1547139}
                ]}
                """,
                MediaType.APPLICATION_JSON));

    final ResolveurNomCanonique resolveur = resolveurAvecServeur(serveur, restClient);
    final ResultatResolution resultat = resolveur.resoudreNomCanonique("artiste", "Young Thug");

    assertEquals("Young Thug", resultat.nom());
    assertEquals(SourceResolution.DEEZER, resultat.source());
    serveur.verify();
  }

  // Un homonyme approximatif plus populaire ne doit jamais l'emporter sur une correspondance
  // exacte du nom recherché.
  @Test
  void resoudreNomCanonique_artiste_exactMatchMoinsPopulaire_priméSurHomonymePopulaire() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    final RestClient restClient = builder.build();

    serveur
        .expect(requestTo(org.hamcrest.Matchers.containsString("/search/artist")))
        .andRespond(
            withSuccess(
                """
                {"data":[
                  {"name":"The Hall Effect","nb_fan":20076},
                  {"name":"The Halo Effect","nb_fan":10837}
                ]}
                """,
                MediaType.APPLICATION_JSON));

    final ResolveurNomCanonique resolveur = resolveurAvecServeur(serveur, restClient);
    final ResultatResolution resultat =
        resolveur.resoudreNomCanonique("artiste", "The Halo Effect");

    assertEquals("The Halo Effect", resultat.nom());
    assertEquals(SourceResolution.DEEZER, resultat.source());
    serveur.verify();
  }

  @Test
  void resoudreNomCanonique_artiste_candidatPopulaireSousLeSeuil_ignore() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    final RestClient restClient = builder.build();

    serveur
        .expect(requestTo(org.hamcrest.Matchers.containsString("/search/artist")))
        .andRespond(
            withSuccess(
                """
                {"data":[
                  {"name":"Ed Sheeran","nb_fan":100000000},
                  {"name":"Daft Punk","nb_fan":5000000}
                ]}
                """,
                MediaType.APPLICATION_JSON));

    final ResolveurNomCanonique resolveur = resolveurAvecServeur(serveur, restClient);
    final ResultatResolution resultat = resolveur.resoudreNomCanonique("artiste", "Daft Punk");

    // "Ed Sheeran" reste sous le seuil face à "Daft Punk" malgré sa popularité
    // : elle ne départage que les candidats au-dessus du seuil de similarité.
    assertEquals("Daft Punk", resultat.nom());
    assertEquals(SourceResolution.DEEZER, resultat.source());
    serveur.verify();
  }

  @Test
  void resoudreNomCanonique_artiste_popularitAbsenteDuCandidat_traiteeCommeNulle() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    final RestClient restClient = builder.build();

    serveur
        .expect(requestTo(org.hamcrest.Matchers.containsString("/search/artist")))
        .andRespond(
            withSuccess(
                """
                {"data":[{"name":"Daft Punk"}]}
                """,
                MediaType.APPLICATION_JSON));

    final ResolveurNomCanonique resolveur = resolveurAvecServeur(serveur, restClient);
    final ResultatResolution resultat = resolveur.resoudreNomCanonique("artiste", "daft punk");

    assertEquals("Daft Punk", resultat.nom());
    assertEquals(SourceResolution.DEEZER, resultat.source());
    serveur.verify();
  }

  @Test
  void resoudreNomCanonique_artiste_similariteTropFaible_retourneInchange() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    final RestClient restClient = builder.build();

    serveur
        .expect(requestTo(org.hamcrest.Matchers.containsString("/search/artist")))
        .andRespond(
            withSuccess(
                """
                {"data":[{"name":"Artiste Completement Different"}]}
                """,
                MediaType.APPLICATION_JSON));

    final ResolveurNomCanonique resolveur = resolveurAvecServeur(serveur, restClient);
    final ResultatResolution resultat = resolveur.resoudreNomCanonique("artiste", "Daft Punk");

    assertEquals("Daft Punk", resultat.nom());
    assertEquals(SourceResolution.INCHANGE, resultat.source());
    serveur.verify();
  }

  /**
   * non-régression : sans le vrai artiste dans le pool Deezer, un homonyme rimé mais mieux
   * référencé ne doit plus franchir le seuil de confiance (corruption réelle constatée en
   * production avant relèvement du seuil 0.7 -> 0.85).
   */
  @ParameterizedTest
  @CsvSource({"Monolord,Jon Lord", "The Brooks,The Kooks", "Sara Correia,Sara Carreira"})
  void resoudreNomCanonique_artiste_homonymeRimeAbsentDuPool_retourneInchange(
      final String nomReel, final String homonyme) {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    final RestClient restClient = builder.build();

    serveur
        .expect(requestTo(org.hamcrest.Matchers.containsString("/search/artist")))
        .andRespond(
            withSuccess(
                "{\"data\":[{\"name\":\"" + homonyme + "\",\"nb_fan\":999999}]}",
                MediaType.APPLICATION_JSON));

    final ResolveurNomCanonique resolveur = resolveurAvecServeur(serveur, restClient);
    final ResultatResolution resultat = resolveur.resoudreNomCanonique("artiste", nomReel);

    assertEquals(nomReel, resultat.nom());
    assertEquals(SourceResolution.INCHANGE, resultat.source());
    serveur.verify();
  }

  @ParameterizedTest
  @CsvSource({
    "U2 Experience,Lux Experience",
    "Abba Gold,Ebba Gold",
    "Julien Santini,Julia Santini"
  })
  void resoudreNomCanonique_artiste_autreArtisteAZeroQuatreVingtNeuf_retourneInchange(
      final String nomReel, final String autreArtiste) {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    final RestClient restClient = builder.build();

    serveur
        .expect(requestTo(org.hamcrest.Matchers.containsString("/search/artist")))
        .andRespond(
            withSuccess(
                "{\"data\":[{\"name\":\"" + autreArtiste + "\",\"nb_fan\":999999}]}",
                MediaType.APPLICATION_JSON));

    final ResolveurNomCanonique resolveur = resolveurAvecServeur(serveur, restClient);
    final ResultatResolution resultat = resolveur.resoudreNomCanonique("artiste", nomReel);

    assertEquals(nomReel, resultat.nom());
    assertEquals(SourceResolution.INCHANGE, resultat.source());
    serveur.verify();
  }

  @ParameterizedTest
  @CsvSource({"Gauvin Sers,Gauvain Sers", "Dunia Batma,Dounia Batma", "Jean Jass,Jeanjass"})
  void resoudreNomCanonique_artiste_varianteOrthographique_retourneLeNomDeezer(
      final String nomBrut, final String nomDeezer) {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    final RestClient restClient = builder.build();

    serveur
        .expect(requestTo(org.hamcrest.Matchers.containsString("/search/artist")))
        .andRespond(
            withSuccess(
                "{\"data\":[{\"name\":\"" + nomDeezer + "\",\"nb_fan\":1000}]}",
                MediaType.APPLICATION_JSON));

    final ResolveurNomCanonique resolveur = resolveurAvecServeur(serveur, restClient);
    final ResultatResolution resultat = resolveur.resoudreNomCanonique("artiste", nomBrut);

    assertEquals(nomDeezer, resultat.nom());
    assertEquals(SourceResolution.DEEZER, resultat.source());
    serveur.verify();
  }

  @Test
  void resoudreNomCanonique_salle_retourneNomInchangeSansHttp() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    final RestClient restClient = builder.build();

    final ResolveurNomCanonique resolveur = resolveurAvecServeur(serveur, restClient);
    final ResultatResolution resultat = resolveur.resoudreNomCanonique("salle", "Accor Arena");

    assertEquals("Accor Arena", resultat.nom());
    assertEquals(SourceResolution.INCHANGE, resultat.source());
    serveur.verify();
  }

  // --- BilanFetch ---

  @Test
  void preleverBilan_appelReussi_compteUnAppelSansErreur() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    final RestClient restClient = builder.build();

    serveur
        .expect(requestTo(org.hamcrest.Matchers.containsString("/search/artist")))
        .andRespond(
            withSuccess(
                """
                {"data":[{"name":"Daft Punk"}]}
                """,
                MediaType.APPLICATION_JSON));

    final ResolveurNomCanonique resolveur = resolveurAvecServeur(serveur, restClient);
    resolveur.resoudreNomCanonique("artiste", "daft punk");

    final BilanFetch bilan = resolveur.preleverBilan();
    assertEquals(1, bilan.appels());
    assertEquals(0, bilan.erreursHttp());
  }

  @Test
  void preleverBilan_erreurHttp_compteUneErreur() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    final RestClient restClient = builder.build();

    serveur
        .expect(requestTo(org.hamcrest.Matchers.containsString("/search/artist")))
        .andRespond(withServerError());

    final ResolveurNomCanonique resolveur = resolveurAvecServeur(serveur, restClient);
    resolveur.resoudreNomCanonique("artiste", "Daft Punk");

    final BilanFetch bilan = resolveur.preleverBilan();
    assertEquals(1, bilan.appels());
    assertEquals(1, bilan.erreursHttp());
  }

  @Test
  void preleverBilan_resultatEnCache_neCompteAucunAppel() {
    final RestClient.Builder builder = RestClient.builder();
    // Aucune expectation : un appel HTTP réel ferait échouer le test
    // (MockRestServiceServer), ce qui est voulu pour un résultat en cache.
    MockRestServiceServer.bindTo(builder).build();
    final RestClient restClient = builder.build();

    final Cache<String, ResultatResolution> cache = Caffeine.newBuilder().build();
    cache.put("artiste:daft punk", new ResultatResolution("Daft Punk", SourceResolution.DEEZER));

    final ResolveurNomCanonique resolveur = new ResolveurNomCanonique(restClient, cache);
    resolveur.resoudreNomCanonique("artiste", "daft punk");

    final BilanFetch bilan = resolveur.preleverBilan();
    assertEquals(0, bilan.appels());
  }

  @Test
  void preleverBilan_apresPrelevement_remetLesCompteursAZero() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    final RestClient restClient = builder.build();

    serveur
        .expect(requestTo(org.hamcrest.Matchers.containsString("/search/artist")))
        .andRespond(withServerError());

    final ResolveurNomCanonique resolveur = resolveurAvecServeur(serveur, restClient);
    resolveur.resoudreNomCanonique("artiste", "Daft Punk");
    resolveur.preleverBilan();

    final BilanFetch second = resolveur.preleverBilan();
    assertEquals(0, second.appels());
    assertEquals(0, second.erreursHttp());
  }

  @Test
  void resoudreNomCanonique_erreurPuisReponse_nEstPasMemoriseeEnEchec() {
    final RestClient.Builder builder = RestClient.builder();
    final MockRestServiceServer serveur = MockRestServiceServer.bindTo(builder).build();
    final RestClient restClient = builder.build();
    serveur
        .expect(requestTo(org.hamcrest.Matchers.containsString("/search/artist")))
        .andRespond(withServerError());
    serveur
        .expect(requestTo(org.hamcrest.Matchers.containsString("/search/artist")))
        .andRespond(
            withSuccess("{\"data\":[{\"name\":\"Daft Punk\"}]}", MediaType.APPLICATION_JSON));
    final ResolveurNomCanonique resolveur = resolveurAvecServeur(serveur, restClient);
    resolveur.resoudreNomCanonique("artiste", "daft punk");

    assertEquals("Daft Punk", resolveur.resoudreNomCanonique("artiste", "daft punk").nom());
    serveur.verify();
  }
}
