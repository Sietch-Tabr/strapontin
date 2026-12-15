/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;
import org.junit.jupiter.api.Test;

/**
 * Le journal d'accès ne doit pas garder la chaîne de requête : les liens
 * d'invitation et de réinitialisation y portent un jeton.
 * @since 3.2.4
 * @author Kwaite
 */
class JournalAccesSansJetonTest {

  @Test
  void motifDuJournalDAcces_motifConfigure_neContientNiLaRequeteCompleteNiLaChaineDeRequete()
      throws IOException {
    final Properties proprietes = new Properties();
    try (InputStream flux = getClass().getResourceAsStream("/application.properties")) {
      assertNotNull(flux);
      proprietes.load(flux);
    }

    final String motif = proprietes.getProperty("server.tomcat.accesslog.pattern");

    assertNotNull(motif);
    assertFalse(motif.contains("%r"));
    assertFalse(motif.contains("%q"));
    // Les motifs nommés de Tomcat incluent la requête complète sans écrire « %r ».
    assertFalse("common".equals(motif) || "combined".equals(motif));
  }
}
