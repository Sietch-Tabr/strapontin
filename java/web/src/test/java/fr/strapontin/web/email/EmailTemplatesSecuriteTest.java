/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.email;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Tests des gabarits d'email de sécurité.
 *
 * @since 3.1.1
 * @author Kwaite
 */
class EmailTemplatesSecuriteTest {

  @Test
  void alerteNouvelAppareil_nomEtUserAgent_afficheLeNomLisibleEtLeUserAgentBrutEchappe() {
    final String html =
        EmailTemplatesSecurite.alerteNouvelAppareil(
            "PWA sur iPhone",
            "Mozilla/5.0 (iPhone) <test>",
            "6 décembre 2026 à 14 h 05",
            "https://exemple.fr");

    assertTrue(html.contains(">PWA sur iPhone<"));
    assertTrue(html.contains("Mozilla/5.0 (iPhone) &lt;test&gt;"));
    assertTrue(html.indexOf("PWA sur iPhone") < html.indexOf("Mozilla/5.0"));
  }

  @Test
  void alerteNouvelAppareil_connexionDatee_donneLaDateEtLHeureDeLaConnexion() {
    final String html =
        EmailTemplatesSecurite.alerteNouvelAppareil(
            "PWA", "UA", "6 décembre 2026 à 14 h 05", "https://exemple.fr");

    assertTrue(html.contains("le 6 décembre 2026 à 14 h 05"));
  }

  @Test
  void alerteEchecsConnexion_plageDeTentatives_donneLeNombreDeTentativesEtLaPlage() {
    final String html =
        EmailTemplatesSecurite.alerteEchecsConnexion(
            5, "entre 14 h 05 et 14 h 20", "https://exemple.fr");

    assertTrue(html.contains("5 tentatives de connexion infructueuses"));
    assertTrue(html.contains("entre 14 h 05 et 14 h 20"));
  }

  @Test
  void quandEtPlage_instantsUtc_formatentEnHeureDeParis() {
    final java.time.Instant instant = java.time.Instant.parse("2026-12-06T13:20:00Z");

    assertEquals("6 décembre 2026 à 14 h 20", EmailTemplatesSecurite.quand(instant));
    assertEquals("entre 14 h 05 et 14 h 20", EmailTemplatesSecurite.plage(instant, 15));
  }

  @Test
  void identifiantOublie_identifiant_laisseLeNomEchappeEtLeLienDeConnexion() {
    final String html = EmailTemplatesSecurite.identifiantOublie("alice<b>", "https://exemple.fr");

    assertTrue(html.contains(">alice&lt;b&gt;<"));
    assertTrue(html.contains("https://exemple.fr/login"));
  }
}
