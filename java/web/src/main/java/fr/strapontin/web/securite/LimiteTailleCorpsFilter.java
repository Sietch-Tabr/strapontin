/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Refuse tout corps de requête au-delà d'une taille explicite, avant qu'il
 * soit lu en entier : sans cela, un corps de plusieurs Mo est avalé par
 * l'analyseur JSON, authentifié ou non. Une taille annoncée trop grande est
 * refusée aussitôt (413) ; un corps sans taille annoncée est coupé à la limite.
 * @since 3.2.3
 * @author Kwaite
 */
public class LimiteTailleCorpsFilter extends OncePerRequestFilter {

  /** Limite des corps de requête, en octets. */
  public static final long LIMITE_DEFAUT = 128L * 1024;

  /** Limite de l'import de préférences (fichier de 1 Mo, multipart compris). */
  public static final long LIMITE_IMPORT = 2L * 1024 * 1024;

  private static final String CHEMIN_IMPORT = "/api/preferences/importer";
  private static final String CORPS_REFUS = "{\"erreur\":\"Requête trop volumineuse.\"}";

  /** Filtre sans état. */
  public LimiteTailleCorpsFilter() {
    super();
  }

  @Override
  protected void doFilterInternal(
      final HttpServletRequest request,
      final HttpServletResponse response,
      final FilterChain chaine)
      throws ServletException, IOException {
    final long limite = limitePour(request.getServletPath());
    if (request.getContentLengthLong() > limite) {
      response.setStatus(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE);
      response.setContentType("application/json;charset=UTF-8");
      response.getOutputStream().write(CORPS_REFUS.getBytes(StandardCharsets.UTF_8));
      return;
    }
    chaine.doFilter(new RequeteBornee(request, limite), response);
  }

  /**
   * @param chemin chemin de la requête
   * @return la taille maximale du corps, en octets
   */
  /* package-private : appelé par les tests (même package). */
  static long limitePour(final String chemin) {
    return CHEMIN_IMPORT.equals(chemin) ? LIMITE_IMPORT : LIMITE_DEFAUT;
  }

  /** Requête dont la lecture du corps s'arrête, en erreur, au-delà de la limite. */
  private static final class RequeteBornee extends HttpServletRequestWrapper {

    private final long limite;

    /* package-private : classe privée du filtre. */
    RequeteBornee(final HttpServletRequest requete, final long limite) {
      super(requete);
      this.limite = limite;
    }

    @Override
    public ServletInputStream getInputStream() throws IOException {
      return new FluxBorne(super.getInputStream(), limite);
    }
  }

  /** Flux qui lève une erreur d'entrée-sortie dès que la limite est dépassée. */
  private static final class FluxBorne extends ServletInputStream {

    private final ServletInputStream source;
    private final long limite;
    private long lus;

    /* package-private : classe privée du filtre. */
    FluxBorne(final ServletInputStream source, final long limite) {
      super();
      this.source = source;
      this.limite = limite;
    }

    @Override
    public int read() throws IOException {
      final int octet = source.read();
      if (octet >= 0) {
        compter(1);
      }
      return octet;
    }

    @Override
    public int read(final byte[] tampon, final int debut, final int longueur) throws IOException {
      final int lu = source.read(tampon, debut, longueur);
      if (lu > 0) {
        compter(lu);
      }
      return lu;
    }

    private void compter(final int nombre) throws IOException {
      lus += nombre;
      if (lus > limite) {
        throw new IOException("Corps de requête trop volumineux.");
      }
    }

    @Override
    public boolean isFinished() {
      return source.isFinished();
    }

    @Override
    public boolean isReady() {
      return source.isReady();
    }

    @Override
    public void setReadListener(final ReadListener lecteur) {
      source.setReadListener(lecteur);
    }
  }
}
