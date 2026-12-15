/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.sites;

import fr.strapontin.core.ConcertBrut;
import fr.strapontin.core.Normalisation;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Programmation du Kilowatt (Vitry-sur-Seine), qui vend ses billets sur
 * Placeminute : la page de la salle liste ses événements à venir, chacun avec
 * son titre, sa date, son heure et son adresse.
 * @since 3.2.5
 * @author Kwaite
 */
public class SiteKilowatt extends SourceSiteSalle {

  /* package-private : utilisée par les tests. */
  static final String ADRESSE_SALLE =
      "https://www.placeminute.com/place/val-de-marne/le-kilowatt,7482.html";
  /* package-private : utilisée par les tests. */
  static final LieuSite LIEU = new LieuSite("Le Kilowatt", "Vitry-sur-Seine", "94", "94400");

  private static final Logger LOG = LoggerFactory.getLogger(SiteKilowatt.class);
  private static final String HOTE = "https://www.placeminute.com";
  private static final DateTimeFormatter JOUR = DateTimeFormatter.ofPattern("dd/MM/yyyy");
  // « Le 29/01/2027 à 19:00 »
  private static final Pattern DATE_HEURE =
      Pattern.compile("(\\d{2}/\\d{2}/\\d{4})(?:\\s+à\\s+(\\d{1,2}):(\\d{2}))?");

  /**
   * @param client lecteur de pages du site
   */
  public SiteKilowatt(final ClientSiteSalle client) {
    super(client);
  }

  @Override
  public String identifiantSite() {
    return "kilowatt";
  }

  @Override
  protected List<ConcertBrut> collecter(final LecteurPages lecteur) {
    return extraire(lecteur.lire(ADRESSE_SALLE));
  }

  /* package-private : testé sur une page réelle enregistrée. */
  static List<ConcertBrut> extraire(final String html) {
    final List<ConcertBrut> concerts = new ArrayList<>();
    for (final Element fiche : Jsoup.parse(html).select("#events-list .card")) {
      final Element lien = fiche.selectFirst("a.card-infos");
      final Element titre = fiche.selectFirst(".card-title");
      final Element quand = fiche.selectFirst(".card-text");
      if (lien == null || titre == null || quand == null) {
        continue;
      }
      final Matcher date = DATE_HEURE.matcher(quand.ownText());
      final LocalDate jour = date.find() ? jourOuNull(date.group(1)) : null;
      final String adresse = lien.attr("href");
      if (jour == null || !adresse.startsWith("/") || adresse.startsWith("//")) {
        LOG.warn(
            "Site Le Kilowatt : fiche ignorée, date ou adresse illisible pour {}", titre.text());
        continue;
      }
      concerts.add(
          concert(
              LIEU,
              "kilowatt",
              Normalisation.normaliserCasse(titre.text().strip()),
              jour,
              heureOuNull(date.group(2), date.group(3)),
              HOTE + adresse));
    }
    return concerts;
  }

  private static LocalTime heureOuNull(final String heures, final String minutes) {
    if (heures == null) {
      return null;
    }
    try {
      return LocalTime.of(Integer.parseInt(heures), Integer.parseInt(minutes));
    } catch (DateTimeException _) {
      return null;
    }
  }

  private static LocalDate jourOuNull(final String texte) {
    try {
      return LocalDate.parse(texte, JOUR);
    } catch (DateTimeParseException _) {
      return null;
    }
  }
}
