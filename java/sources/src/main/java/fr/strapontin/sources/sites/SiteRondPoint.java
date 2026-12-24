/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.sites;

import fr.strapontin.core.ConcertBrut;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.HttpClientErrorException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Programmation du Théâtre du Rond-Point (Paris), qui vend sur sa propre
 * billetterie : le plan du site donne les fiches de la saison, et chaque
 * fiche publie ses séances en données structurées.
 * @since 3.2.8
 * @author Kwaite
 */
public class SiteRondPoint extends SourceSiteSalle {

  /* package-private : utilisée par les tests. */
  static final String PLAN_DU_SITE = "https://www.theatredurondpoint.fr/__sitemap__/fr.xml";

  private static final String RACINE = "https://www.theatredurondpoint.fr/";

  // Noms des deux salles déjà connues des billetteries, pour s'y rattacher.
  /* package-private : utilisée par les tests. */
  static final LieuSite JEAN_TARDIEU =
      new LieuSite("Th du Rond Point -Salle Jean Tardieu", "Paris", "75", "75008");

  /* package-private : utilisée par les tests. */
  static final LieuSite THEATRE =
      new LieuSite("Theatre du Rond-Point Paris 08", "Paris", "75", "75008");

  private static final Logger LOG = LoggerFactory.getLogger(SiteRondPoint.class);
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
  private static final Pattern FICHE =
      Pattern.compile("/fr/programmation/\\d{4}-(\\d{4})/([^/]+)/[^/]+$");
  private static final Set<String> CATEGORIES_SANS_SPECTACLE =
      Set.of(
          "activites-enfants",
          "atelier",
          "categorie",
          "cinema",
          "conference",
          "evenement",
          "paroles-d-artistes");
  private static final Set<String> CATEGORIES_MUSICALES = Set.of("concert", "spectacle-musical");

  private final Clock horloge;

  /**
   * @param client lecteur de pages du site
   */
  public SiteRondPoint(final ClientSiteSalle client) {
    this(client, Clock.system(PARIS));
  }

  /* package-private : horloge fixée par les tests. */
  SiteRondPoint(final ClientSiteSalle client, final Clock horloge) {
    super(client);
    this.horloge = Objects.requireNonNull(horloge, "horloge");
  }

  @Override
  public String identifiantSite() {
    return "rondpoint";
  }

  @Override
  protected List<ConcertBrut> collecter(final LecteurPages lecteur) {
    final LocalDate aujourdhui = LocalDate.now(horloge);
    final List<ConcertBrut> concerts = new ArrayList<>();
    for (final String adresse : fiches(lecteur.lire(PLAN_DU_SITE), aujourdhui.getYear())) {
      try {
        extraire(lecteur.lire(adresse), adresse).stream()
            .filter(c -> !LocalDate.parse(c.date()).isBefore(aujourdhui))
            .forEach(concerts::add);
      } catch (HttpClientErrorException.NotFound _) {
        // Fiche retirée mais encore au plan du site : ses séances n'existent plus.
        LOG.warn("Site Rond-Point : fiche introuvable {}", adresse);
      }
    }
    return concerts;
  }

  /* package-private : testé sur un plan du site réel enregistré. */
  static List<String> fiches(final String plan, final int annee) {
    final List<String> adresses = new ArrayList<>();
    for (final Element adresse : Jsoup.parse(plan).select("loc")) {
      final Matcher fiche = FICHE.matcher(adresse.text().strip());
      // Le plan ne choisit jamais l'hôte que le worker interroge.
      if (adresse.text().strip().startsWith(RACINE)
          && fiche.find()
          && Integer.parseInt(fiche.group(1)) >= annee
          && !CATEGORIES_SANS_SPECTACLE.contains(fiche.group(2))) {
        adresses.add(adresse.text().strip());
      }
    }
    return adresses;
  }

  /* package-private : testé sur une page réelle enregistrée. */
  static List<ConcertBrut> extraire(final String html, final String adresse) {
    final Matcher fiche = FICHE.matcher(adresse);
    final String classement =
        fiche.find() && CATEGORIES_MUSICALES.contains(fiche.group(2)) ? "music" : "theatre";
    final List<ConcertBrut> concerts = new ArrayList<>();
    for (final Element bloc : Jsoup.parse(html).select("script[type=application/ld+json]")) {
      for (final JsonNode noeud : lireJson(bloc.data(), adresse)) {
        final ConcertBrut seance = seance(noeud, adresse, classement);
        if (seance != null) {
          concerts.add(seance);
        }
      }
    }
    return concerts;
  }

  private static List<JsonNode> lireJson(final String texte, final String adresse) {
    try {
      final JsonNode racine = JSON.readTree(texte);
      return racine.isArray() ? racine.valueStream().toList() : List.of(racine);
    } catch (JacksonException _) {
      LOG.warn("Site Rond-Point : données structurées illisibles {}", adresse);
      return List.of();
    }
  }

  private static ConcertBrut seance(
      final JsonNode noeud, final String adresse, final String classement) {
    final String titre = noeud.path("name").asString("").strip();
    if (!noeud.path("@type").asString("").endsWith("Event") || titre.isEmpty()) {
      return null;
    }
    final OffsetDateTime debut;
    try {
      debut = OffsetDateTime.parse(noeud.path("startDate").asString(""));
    } catch (DateTimeParseException _) {
      LOG.warn("Site Rond-Point : séance sans date lisible {}", adresse);
      return null;
    }
    final boolean tardieu =
        noeud.path("location").path("name").asString("").contains("Jean Tardieu");
    final JsonNode offre = noeud.path("offers").path("offers").path(0);
    final ConcertBrut base =
        concert(
            tardieu ? JEAN_TARDIEU : THEATRE,
            tardieu ? "rondpoint:tardieu" : "rondpoint",
            titre,
            debut.toLocalDate(),
            debut.toLocalTime(),
            lien(offre, adresse));
    return base.copier()
        .classification(classement)
        .statut(statut(noeud.path("eventStatus").asString(""), offre))
        .construire();
  }

  private static String lien(final JsonNode offre, final String adresse) {
    final String billetterie = offre.path("url").asString(adresse);
    return billetterie.startsWith("https://") ? billetterie : adresse;
  }

  private static String statut(final String evenement, final JsonNode offre) {
    if (evenement.endsWith("EventCancelled")) {
      return "cancelled";
    }
    if (evenement.endsWith("EventPostponed")) {
      return "postponed";
    }
    if (evenement.endsWith("EventRescheduled")) {
      return "rescheduled";
    }
    return offre.path("availability").asString("").endsWith("SoldOut") ? "offsale" : null;
  }
}
