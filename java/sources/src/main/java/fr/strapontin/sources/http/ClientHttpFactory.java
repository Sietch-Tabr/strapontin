/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.http;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.InterceptingClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;

/**
 * Fabrique de {@link JdkClientHttpRequestFactory} à timeouts explicites
 * (HTTP/3 dès qu'une API tierce le supportera), partagée entre les
 * sources qui en ont besoin (Eventim, Ticketmaster, Wikidata, Deezer).
 * @since 2.7.0
 * @author Kwaite
 */
public final class ClientHttpFactory {

  // Large pour 200 événements Ticketmaster, étroit devant le tas.
  private static final int TAILLE_REPONSE_MAX = 20 * 1024 * 1024;

  private ClientHttpFactory() {}

  /**
   * Crée une fabrique de requêtes HTTP avec timeouts explicites — le
   * timeout de connexion se configure sur le {@link HttpClient} sous-jacent,
   * {@link JdkClientHttpRequestFactory} n'expose que le timeout de lecture.
   * @param connexion durée maximale d'établissement de la connexion
   * @param lecture durée maximale d'attente d'une réponse (connexion établie)
   * @return fabrique configurée, qui refuse une réponse de plus de 20 Mo
   */
  // HttpClient jamais fermé : partagé, pool de connexions réutilisé, pas un
  // usage ponctuel.
  @SuppressWarnings("PMD.CloseResource")
  public static ClientHttpRequestFactory creerRequestFactory(
      final Duration connexion, final Duration lecture) {
    final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(connexion).build();
    final JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
    factory.setReadTimeout(lecture);
    return new InterceptingClientHttpRequestFactory(factory, List.of(ClientHttpFactory::borner));
  }

  private static ClientHttpResponse borner(
      final HttpRequest requete, final byte[] corps, final ClientHttpRequestExecution suite)
      throws IOException {
    return new ReponseBornee(suite.execute(requete, corps));
  }

  private record ReponseBornee(ClientHttpResponse reponse) implements ClientHttpResponse {

    @Override
    public HttpStatusCode getStatusCode() throws IOException {
      return reponse.getStatusCode();
    }

    @Override
    public String getStatusText() throws IOException {
      return reponse.getStatusText();
    }

    @Override
    public HttpHeaders getHeaders() {
      return reponse.getHeaders();
    }

    @Override
    public InputStream getBody() throws IOException {
      return new FluxBorne(reponse.getBody());
    }

    @Override
    public void close() {
      reponse.close();
    }
  }

  /** Flux de réponse qui échoue au-delà de la taille admise. */
  private static final class FluxBorne extends FilterInputStream {
    private long lus;

    private FluxBorne(final InputStream flux) {
      super(flux);
    }

    @Override
    public int read() throws IOException {
      final int octet = super.read();
      compter(octet < 0 ? 0 : 1);
      return octet;
    }

    @Override
    public int read(final byte[] tampon, final int debut, final int longueur) throws IOException {
      final int nombre = super.read(tampon, debut, longueur);
      compter(Math.max(nombre, 0));
      return nombre;
    }

    private void compter(final int nombre) throws IOException {
      lus += nombre;
      if (lus > TAILLE_REPONSE_MAX) {
        throw new IOException("Réponse externe supérieure à " + TAILLE_REPONSE_MAX + " octets.");
      }
    }
  }
}
