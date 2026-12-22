/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.sites;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Tests de {@link RobotsTxt} sur les fichiers réels des sites de salles.
 *
 * @since 3.0.6
 * @author Kwaite
 */
class RobotsTxtTest {

  private static final String AGENT = "strapontinbot";

  @Test
  void autorise_robotsDuTriton_interditLesZonesPriveesSeulement() {
    final RobotsTxt regles =
        RobotsTxt.analyser(
            """
            User-agent: *
            Allow: /
            Disallow: /admin
            Disallow: /espace
            Sitemap: https://letriton.com/sitemap.xml
            """,
            AGENT);

    assertTrue(regles.autorise("/agenda"));
    assertFalse(regles.autorise("/admin/utilisateurs"));
    assertFalse(regles.autorise("/espace"));
  }

  @Test
  void autorise_groupeNommantNotreRobot_primeSurLeGroupeGenerique() {
    final RobotsTxt regles =
        RobotsTxt.analyser(
            """
            User-agent: *
            Disallow: /

            User-agent: StrapontinBot
            Disallow: /prive
            """,
            AGENT);

    assertTrue(regles.autorise("/agenda"));
    assertFalse(regles.autorise("/prive/x"));
  }

  @Test
  void autorise_disallowVide_nInterditRien() {
    final RobotsTxt regles = RobotsTxt.analyser("User-agent : *\nDisallow :\n", AGENT);

    assertTrue(regles.autorise("/n-importe-quoi"));
  }

  @Test
  void autorise_robotsCommentaireSeul_nInterditRien() {
    final RobotsTxt regles =
        RobotsTxt.analyser("# This file is to prevent the crawling and indexing\n", AGENT);

    assertTrue(regles.autorise("/agenda"));
  }

  @Test
  void autorise_cheminAvecRequete_respecteLePrefixeInterdit() {
    final RobotsTxt regles =
        RobotsTxt.analyser("User-agent: *\nDisallow: /*?token=\nDisallow: /compte\n", AGENT);

    assertFalse(regles.autorise("/compte?x=1"));
    assertTrue(regles.autorise("/fr/concerts"));
  }

  @Test
  void autorise_reglesLibres_nInterditRien() {
    assertTrue(RobotsTxt.LIBRE.autorise("/tout"));
  }

  @Test
  void autorise_allowPlusLongQueDisallow_l_emporte() {
    final RobotsTxt regles =
        RobotsTxt.analyser("User-agent: *\nDisallow: /agenda\nAllow: /agenda/public\n", AGENT);

    assertFalse(regles.autorise("/agenda/prive"));
    assertTrue(regles.autorise("/agenda/public/2026"));
  }

  @Test
  void autorise_regleEgale_allowEstLaMoinsRestrictive() {
    final RobotsTxt regles =
        RobotsTxt.analyser("User-agent: *\nDisallow: /page\nAllow: /page\n", AGENT);

    assertTrue(regles.autorise("/page"));
  }

  @Test
  void autorise_jokerEtFinDeChemin_sontAppliques() {
    final RobotsTxt regles =
        RobotsTxt.analyser("User-agent: *\nDisallow: /*.pdf$\nDisallow: /fr/*/prive\n", AGENT);

    assertFalse(regles.autorise("/docs/programme.pdf"));
    assertTrue(regles.autorise("/docs/programme.pdf?v=2"));
    assertTrue(regles.autorise("/docs/programme.html"));
    assertFalse(regles.autorise("/fr/paris/prive/x"));
    assertTrue(regles.autorise("/fr/paris/public"));
  }

  @Test
  void autorise_groupeNommantNotreRobotSansRegle_ignoreLeGroupeGenerique() {
    final RobotsTxt regles =
        RobotsTxt.analyser(
            "User-agent: *\nDisallow: /\n\nUser-agent: strapontinbot\nDisallow:\n", AGENT);

    assertTrue(regles.autorise("/agenda"));
  }

  @Test
  void delai_crawlDelayDuGroupe_estLuEtPlafonne() {
    assertEquals(
        Optional.of(Duration.ofMillis(5500)),
        RobotsTxt.analyser("User-agent: *\nCrawl-delay: 5.5\n", AGENT).delai());
    assertEquals(
        Optional.of(Duration.ofSeconds(30)),
        RobotsTxt.analyser("User-agent: *\nCrawl-delay: 100000\n", AGENT).delai());
    assertEquals(
        Optional.of(Duration.ofSeconds(1)),
        RobotsTxt.analyser(
                "User-agent: *\nCrawl-delay: 10\n\nUser-agent: strapontinbot\nCrawl-delay: 1\n",
                AGENT)
            .delai());
    assertEquals(
        Optional.empty(), RobotsTxt.analyser("User-agent: *\nCrawl-delay: abc\n", AGENT).delai());
    assertEquals(Optional.empty(), RobotsTxt.LIBRE.delai());
  }

  @Test
  void autorise_motifAJokersMultiples_repondSansExploser() {
    final RobotsTxt regles =
        RobotsTxt.analyser("User-agent: *\nDisallow: /" + "*a".repeat(12) + "b\n", "strapontinbot");

    org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(
        java.time.Duration.ofSeconds(2),
        () -> org.junit.jupiter.api.Assertions.assertTrue(regles.autorise("/" + "a".repeat(5000))));
  }
}
