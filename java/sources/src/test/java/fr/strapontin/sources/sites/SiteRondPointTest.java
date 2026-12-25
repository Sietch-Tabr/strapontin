/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.sites;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import fr.strapontin.core.ConcertBrut;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;

/**
 * Tests de {@link SiteRondPoint} sur le plan du site et une fiche réels du
 * 24/12/2026.
 *
 * @since 3.2.8
 * @author Kwaite
 */
class SiteRondPointTest {

  private static final String ADRESSE =
      "https://www.theatredurondpoint.fr/fr/programmation/2026-2027/theatre/ellen-babic-1";

  private final List<ConcertBrut> seances =
      SiteRondPoint.extraire(FixturesSites.lire("rondpoint-ellen-babic.html"), ADRESSE);

  @Test
  void extraire_ficheReelle_retourneChaqueSeance() {
    assertEquals(12, seances.size());
  }

  @Test
  void extraire_ficheReelle_porteSalleDateHeureEtBilletterie() {
    final ConcertBrut seance =
        seances.stream().filter(c -> "2027-01-24".equals(c.date())).findFirst().orElseThrow();

    assertEquals("Ellen Babić", seance.artiste());
    assertEquals("15:00", seance.heure());
    assertEquals(SiteRondPoint.JEAN_TARDIEU.nom(), seance.salle());
    assertEquals("site_salle:rondpoint:tardieu", seance.salleSourceId());
    assertEquals("theatre", seance.classification());
    assertNull(seance.statut());
    assertTrue(seance.url().startsWith("https://billetterie.theatredurondpoint.fr/"));
  }

  @Test
  void extraire_seanceAnnulee_porteLeStatut() {
    final String html =
        "<script type=\"application/ld+json\">{\"@type\":\"Event\",\"name\":\"Oum\","
            + "\"startDate\":\"2027-01-14T21:00:00+01:00\","
            + "\"eventStatus\":\"https://schema.org/EventCancelled\"}</script>";

    final ConcertBrut seance = SiteRondPoint.extraire(html, ADRESSE).getFirst();

    assertEquals("cancelled", seance.statut());
    assertEquals(SiteRondPoint.THEATRE.nom(), seance.salle());
    assertEquals(ADRESSE, seance.url());
  }

  @Test
  void fiches_planReel_neGardeQueLesSpectaclesDeLaSaison() {
    final List<String> fiches =
        SiteRondPoint.fiches(FixturesSites.lire("rondpoint-plan.xml"), 2026);

    assertTrue(fiches.contains(ADRESSE));
    assertTrue(fiches.stream().allMatch(f -> f.contains("/2026-2027/")));
    assertTrue(fiches.stream().noneMatch(f -> f.contains("/atelier/")));
  }

  @Test
  void lireProgrammation_ficheIntrouvable_gardeLesAutres() {
    final ClientSiteSalle client = mock(ClientSiteSalle.class);
    final String disparue = ADRESSE.replace("ellen-babic-1", "disparue");
    when(client.lire(SiteRondPoint.PLAN_DU_SITE))
        .thenReturn("<urlset><loc>" + disparue + "</loc><loc>" + ADRESSE + "</loc></urlset>");
    when(client.lire(disparue))
        .thenThrow(
            HttpClientErrorException.create(
                HttpStatus.NOT_FOUND, "introuvable", HttpHeaders.EMPTY, new byte[0], null));
    when(client.lire(ADRESSE)).thenReturn(FixturesSites.lire("rondpoint-ellen-babic.html"));
    final Clock mi = Clock.fixed(Instant.parse("2027-01-20T10:00:00Z"), ZoneId.of("Europe/Paris"));

    final List<ConcertBrut> lus = new SiteRondPoint(client, mi).lireProgrammation();

    assertEquals(5, lus.size(), "seules les séances à partir du jour de lecture");
  }
}
