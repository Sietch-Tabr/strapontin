/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.http;

import static org.junit.jupiter.api.Assertions.assertThrows;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Plafond de taille des réponses des API externes.
 *
 * @since 3.2.7
 * @author Kwaite
 */
class ClientHttpFactoryTest {

  @Test
  void creerRequestFactory_reponseDemesuree_estRefusee() throws IOException {
    final HttpServer serveur =
        HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    serveur.createContext(
        "/",
        echange -> {
          echange.sendResponseHeaders(200, 0);
          try (var corps = echange.getResponseBody()) {
            final byte[] bloc = new byte[1024 * 1024];
            for (int i = 0; i < 25; i++) {
              corps.write(bloc);
            }
          }
        });
    serveur.start();
    try {
      final RestClient client =
          RestClient.builder()
              .requestFactory(
                  ClientHttpFactory.creerRequestFactory(
                      Duration.ofSeconds(5), Duration.ofSeconds(5)))
              .build();
      final String adresse =
          "http://"
              + serveur.getAddress().getHostString()
              + ":"
              + serveur.getAddress().getPort()
              + "/";

      assertThrows(
          RestClientException.class,
          () -> client.get().uri(adresse).retrieve().body(byte[].class));
    } finally {
      serveur.stop(0);
    }
  }
}
