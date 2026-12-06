/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.securite;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Ferme une session ouverte depuis plus que la durée absolue, même si elle
 * est utilisée sans interruption : l'inactivité seule la prolongerait sans
 * fin. Placé avant le chargement du contexte de sécurité, la requête est
 * traitée comme non authentifiée.
 * @since 3.2.3
 * @author Kwaite
 */
public class DureeSessionAbsolueFilter extends OncePerRequestFilter {

  /** Durée de vie maximale d'une session, activité comprise. */
  public static final Duration DUREE_MAX = Duration.ofDays(90);

  /** Filtre sans état. */
  public DureeSessionAbsolueFilter() {
    super();
  }

  @Override
  protected void doFilterInternal(
      final HttpServletRequest request,
      final HttpServletResponse response,
      final FilterChain chaine)
      throws ServletException, IOException {
    final HttpSession session = request.getSession(false);
    if (session != null && estTropAncienne(session.getCreationTime())) {
      session.invalidate();
    }
    chaine.doFilter(request, response);
  }

  /**
   * @param creationMs création de la session, en millisecondes depuis l'époque
   * @return vrai si la session a dépassé la durée absolue
   */
  /* package-private : appelé par les tests (même package). */
  static boolean estTropAncienne(final long creationMs) {
    return Instant.ofEpochMilli(creationMs).isBefore(Instant.now().minus(DUREE_MAX));
  }
}
