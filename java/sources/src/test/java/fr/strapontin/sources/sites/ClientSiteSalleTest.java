/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.sites;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import fr.strapontin.core.LectureBornee;
import fr.strapontin.sources.http.ConstantesSources;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/**
 * Tests de {@link ClientSiteSalle} : robot déclaré, robots.txt respecté, refus du site propagés.
 *
 * @since 3.0.6
 * @author Kwaite
 */
class ClientSiteSalleTest {

  private MockRestServiceServer serveur;

  private ClientSiteSalle client() {
    final RestClient.Builder builder =
        RestClient.builder().defaultHeader("User-Agent", ConstantesSources.USER_AGENT_ROBOT);
    serveur = MockRestServiceServer.bindTo(builder).build();
    return new ClientSiteSalle(builder.build(), Duration.ZERO);
  }

  @Test
  void lire_pageAutorisee_lisLeRobotsTxtPuisLaPageAvecLeUserAgentDuRobot() {
    final ClientSiteSalle client = client();
    serveur
        .expect(requestTo("https://exemple.fr/robots.txt"))
        .andExpect(header("User-Agent", ConstantesSources.USER_AGENT_ROBOT))
        .andRespond(withSuccess("User-agent: *\nDisallow: /admin\n", MediaType.TEXT_PLAIN));
    serveur
        .expect(requestTo("https://exemple.fr/agenda"))
        .andExpect(header("User-Agent", ConstantesSources.USER_AGENT_ROBOT))
        .andRespond(withSuccess("<html>agenda</html>", MediaType.TEXT_HTML));

    assertEquals("<html>agenda</html>", client.lire("https://exemple.fr/agenda"));
    serveur.verify();
  }

  @Test
  void lire_pageInterditeParRobotsTxt_leveUneExceptionSansLaRequerir() {
    final ClientSiteSalle client = client();
    serveur
        .expect(requestTo("https://exemple.fr/robots.txt"))
        .andRespond(withSuccess("User-agent: *\nDisallow: /agenda\n", MediaType.TEXT_PLAIN));

    assertThrows(IllegalStateException.class, () -> client.lire("https://exemple.fr/agenda"));
    serveur.verify();
  }

  @Test
  void lire_robotsTxtAbsent_aucuneRestriction() {
    final ClientSiteSalle client = client();
    serveur
        .expect(requestTo("https://exemple.fr/robots.txt"))
        .andRespond(withStatus(HttpStatus.NOT_FOUND));
    serveur
        .expect(requestTo("https://exemple.fr/agenda"))
        .andRespond(withSuccess("ok", MediaType.TEXT_HTML));

    assertEquals("ok", client.lire("https://exemple.fr/agenda"));
    serveur.verify();
  }

  @Test
  void lire_robotsTxtDeLHote_estLuUneSeuleFoisPourPlusieursPages() {
    final ClientSiteSalle client = client();
    serveur
        .expect(requestTo("https://exemple.fr/robots.txt"))
        .andRespond(withSuccess("", MediaType.TEXT_PLAIN));
    serveur
        .expect(requestTo("https://exemple.fr/a"))
        .andRespond(withSuccess("A", MediaType.TEXT_HTML));
    serveur
        .expect(requestTo("https://exemple.fr/b"))
        .andRespond(withSuccess("B", MediaType.TEXT_HTML));

    assertEquals("A", client.lire("https://exemple.fr/a"));
    assertEquals("B", client.lire("https://exemple.fr/b"));
    serveur.verify();
  }

  @Test
  void lire_siteQuiLimiteLeDebit_propageLeRefusSansInsister() {
    final ClientSiteSalle client = client();
    serveur
        .expect(requestTo("https://exemple.fr/robots.txt"))
        .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

    assertThrows(HttpClientErrorException.class, () -> client.lire("https://exemple.fr/agenda"));
    serveur.verify();
  }

  @Test
  void lire_pageDemesuree_estRefuseeAvantDEtreLueEnEntier() {
    final ClientSiteSalle client = client();
    serveur
        .expect(requestTo("https://exemple.fr/robots.txt"))
        .andRespond(withSuccess("User-agent: *\nDisallow:\n", MediaType.TEXT_PLAIN));
    serveur
        .expect(requestTo("https://exemple.fr/agenda"))
        .andRespond(withSuccess("x".repeat(LectureBornee.MAX_PAGE + 1), MediaType.TEXT_HTML));

    assertThrows(IllegalStateException.class, () -> client.lire("https://exemple.fr/agenda"));
    serveur.verify();
  }

  private List<Duration> pausesApresDeuxLectures(final String crawlDelay, final Duration delai) {
    final List<Duration> pauses = new ArrayList<>();
    final RestClient.Builder builder =
        RestClient.builder().defaultHeader("User-Agent", ConstantesSources.USER_AGENT_ROBOT);
    serveur = MockRestServiceServer.bindTo(builder).build();
    final ClientSiteSalle client = new ClientSiteSalle(builder.build(), delai, pauses::add);
    serveur
        .expect(requestTo("https://exemple.fr/robots.txt"))
        .andRespond(
            withSuccess("User-agent: *\nCrawl-delay: " + crawlDelay + "\n", MediaType.TEXT_PLAIN));
    serveur
        .expect(requestTo("https://exemple.fr/a"))
        .andRespond(withSuccess("a", MediaType.TEXT_HTML));
    serveur
        .expect(requestTo("https://exemple.fr/b"))
        .andRespond(withSuccess("b", MediaType.TEXT_HTML));
    client.lire("https://exemple.fr/a");
    client.lire("https://exemple.fr/b");
    serveur.verify();
    return pauses;
  }

  @Test
  void lire_crawlDelaySuperieurAuDelaiParDefaut_allongeLaPause() {
    assertEquals(
        List.of(Duration.ofSeconds(5), Duration.ofSeconds(5)),
        pausesApresDeuxLectures("5", Duration.ofSeconds(1)));
  }

  @Test
  void lire_crawlDelayInferieurAuDelaiParDefaut_neRaccourcitPasLaPause() {
    assertEquals(
        List.of(Duration.ofSeconds(10), Duration.ofSeconds(10)),
        pausesApresDeuxLectures("5", Duration.ofSeconds(10)));
  }

  @Test
  void lire_redirectionSurLeMemeHote_estSuivie() {
    final ClientSiteSalle client = client();
    serveur
        .expect(requestTo("https://exemple.fr/robots.txt"))
        .andRespond(withStatus(HttpStatus.NOT_FOUND));
    serveur
        .expect(requestTo("https://exemple.fr/agenda"))
        .andRespond(
            withStatus(HttpStatus.MOVED_PERMANENTLY).location(java.net.URI.create("/agenda/")));
    serveur
        .expect(requestTo("https://exemple.fr/agenda/"))
        .andRespond(withSuccess("ok", MediaType.TEXT_HTML));

    assertEquals("ok", client.lire("https://exemple.fr/agenda"));
    serveur.verify();
  }

  @Test
  void lire_redirectionVersUnAutreSite_estRefusee() {
    final ClientSiteSalle client = client();
    serveur
        .expect(requestTo("https://exemple.fr/robots.txt"))
        .andRespond(withStatus(HttpStatus.NOT_FOUND));
    serveur
        .expect(requestTo("https://exemple.fr/agenda"))
        .andRespond(
            withStatus(HttpStatus.FOUND)
                .location(java.net.URI.create("https://ailleurs.fr/agenda")));

    assertThrows(IllegalStateException.class, () -> client.lire("https://exemple.fr/agenda"));
    serveur.verify();
  }

  @Test
  void lire_robotsTxtDeLaVeille_estRelu() {
    final RestClient.Builder builder = RestClient.builder();
    serveur = MockRestServiceServer.bindTo(builder).build();
    final java.time.Instant[] instant = {java.time.Instant.parse("2026-12-22T14:00:00Z")};
    final ClientSiteSalle client =
        new ClientSiteSalle(builder.build(), Duration.ZERO, _ -> {}, () -> instant[0]);
    serveur
        .expect(requestTo("https://exemple.fr/robots.txt"))
        .andRespond(withSuccess("", MediaType.TEXT_PLAIN));
    serveur
        .expect(requestTo("https://exemple.fr/a"))
        .andRespond(withSuccess("A", MediaType.TEXT_HTML));
    serveur
        .expect(requestTo("https://exemple.fr/robots.txt"))
        .andRespond(withSuccess("User-agent: *\nDisallow: /a\n", MediaType.TEXT_PLAIN));
    client.lire("https://exemple.fr/a");

    instant[0] = instant[0].plus(Duration.ofHours(24));

    assertThrows(IllegalStateException.class, () -> client.lire("https://exemple.fr/a"));
    serveur.verify();
  }

  @ParameterizedTest
  @ValueSource(strings = {"http://exemple.fr/agenda", "https://exemple.fr:8443/agenda"})
  void lire_redirectionVersUnAutreSchemaOuPort_estRefusee(final String cible) {
    final ClientSiteSalle client = client();
    serveur
        .expect(requestTo("https://exemple.fr/robots.txt"))
        .andRespond(withStatus(HttpStatus.NOT_FOUND));
    serveur
        .expect(requestTo("https://exemple.fr/agenda"))
        .andRespond(withStatus(HttpStatus.FOUND).location(java.net.URI.create(cible)));

    assertThrows(IllegalStateException.class, () -> client.lire("https://exemple.fr/agenda"));
    serveur.verify();
  }
}
