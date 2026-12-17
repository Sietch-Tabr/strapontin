/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.sites;

import fr.strapontin.core.ConcertBrut;
import fr.strapontin.core.Normalisation;
import fr.strapontin.core.PositionLieu;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Billetterie Placeminute, lue sur la page de chacune de ses salles :
 * chaque fiche donne son titre, sa catégorie, sa date, son heure, sa salle
 * et son département. Une salle de plus est une adresse de plus dans
 * {@link #PAGES_SALLES}, sans code propre à cette salle.
 * @since 3.2.6
 * @author Kwaite
 */
public class SitePlaceminute extends SourceSiteSalle {

  /** Pages des salles Placeminute qui annoncent des concerts. */
  public static final List<String> PAGES_SALLES =
      List.of(
          "https://www.placeminute.com/place/val-de-marne/le-kilowatt,7482.html",
          "https://www.placeminute.com/place/pas-de-calais/le-metaphone,7691.html",
          "https://www.placeminute.com/place/pas-de-calais/le-9-9bis,7831.html",
          "https://www.placeminute.com/place/aude/abbaye-de-fontfroide,10394.html",
          "https://www.placeminute.com/place/paris/eglise-saint-philippe-du-roule,10242.html",
          "https://www.placeminute.com/place/bouches-du-rhone/centre-de-culture-provencale,8485.html");

  private static final Logger LOG = LoggerFactory.getLogger(SitePlaceminute.class);
  private static final String HOTE = "https://www.placeminute.com";
  private static final String CATEGORIE_CONCERT = "Festival & Concert";
  // Rangée sous « Festival & Concert » par Placeminute, hors musique.
  private static final String CATEGORIE_DANSE = "Festival & Concert - Danse";
  private static final DateTimeFormatter JOUR = DateTimeFormatter.ofPattern("dd/MM/yyyy");
  // « Le 29/01/2027 à 19:00 »
  private static final Pattern DATE_HEURE =
      Pattern.compile("(\\d{2}/\\d{2}/\\d{4})(?:\\s+à\\s+(\\d{1,2}):(\\d{2}))?");
  // « Du 19/12/2026 au 02/01/2027 »
  private static final Pattern PLAGE =
      Pattern.compile("Du\\s+\\d{2}/\\d{2}/\\d{4}\\s+au\\s+\\d{2}/\\d{2}/\\d{4}");
  // « / Vitry-Sur-Seine (94) »
  private static final Pattern VILLE_DEPARTEMENT =
      Pattern.compile("/\\s*(.+?)\\s*\\((\\w{2,3})\\)");
  private static final Pattern CODE_POSTAL = Pattern.compile("\\b(\\d{5})\\b");

  /**
   * @param client lecteur de pages du site
   */
  public SitePlaceminute(final ClientSiteSalle client) {
    super(client);
  }

  @Override
  public String identifiantSite() {
    return "placeminute";
  }

  @Override
  protected List<ConcertBrut> collecter(final LecteurPages lecteur) {
    final List<ConcertBrut> concerts = new ArrayList<>();
    for (final String page : PAGES_SALLES) {
      concerts.addAll(extraire(lecteur.lire(page)));
    }
    return concerts;
  }

  /* package-private : testé sur une page réelle enregistrée. */
  static List<ConcertBrut> extraire(final String html) {
    final Document document = Jsoup.parse(html);
    final String codePostal = codePostalDeLaPage(document);
    final String nomDeLaPage = nomDeLaPage(document);
    final List<ConcertBrut> concerts = new ArrayList<>();
    for (final Element fiche : document.select("#events-list .card")) {
      final ConcertBrut concert = concertDeLaFiche(fiche, codePostal, nomDeLaPage);
      if (concert != null) {
        concerts.add(concert);
      }
    }
    return concerts;
  }

  private static ConcertBrut concertDeLaFiche(
      final Element fiche, final String codePostalDeLaPage, final String nomDeLaPage) {
    final Element lien = fiche.selectFirst("a.card-infos");
    final Element titre = fiche.selectFirst(".card-title");
    final Element quand = fiche.selectFirst(".card-text");
    final Element categorie = fiche.selectFirst(".card-category");
    final Element salle = fiche.selectFirst(".card-place a");
    final Element lieu = fiche.selectFirst(".card-place");
    if (Stream.of(lien, titre, quand, categorie, salle, lieu).anyMatch(Objects::isNull)) {
      LOG.warn("Site Placeminute : fiche ignorée, mise en page inattendue");
      return null;
    }
    if (!estUnConcert(categorie.text().strip())) {
      return null;
    }
    final String texteDate = quand.ownText();
    if (PLAGE.matcher(texteDate).find()) {
      LOG.info("Site Placeminute : plage de dates ignorée pour {}", titre.text());
      return null;
    }
    final Matcher date = DATE_HEURE.matcher(texteDate);
    final LocalDate jour = date.find() ? jourOuNull(date.group(1)) : null;
    final Matcher ville = VILLE_DEPARTEMENT.matcher(lieu.ownText());
    final String adresse = lien.attr("href");
    if (jour == null || !ville.find() || !adresseDeLHote(adresse)) {
      LOG.warn(
          "Site Placeminute : fiche ignorée, date, salle ou adresse illisible pour {}",
          titre.text());
      return null;
    }
    final String codePostal = codePostalDeLaSalle(codePostalDeLaPage, nomDeLaPage, salle.text());
    final LieuSite lieuSite =
        new LieuSite(salle.text().strip(), ville.group(1).strip(), ville.group(2), codePostal);
    return concert(
        lieuSite,
        identifiantSalle(lieuSite),
        Normalisation.normaliserCasse(titre.text().strip()),
        jour,
        heureOuNull(date.group(2), date.group(3)),
        HOTE + adresse,
        new PositionLieu(null, null, codePostal));
  }

  private static boolean estUnConcert(final String genre) {
    return genre.startsWith(CATEGORIE_CONCERT) && !CATEGORIE_DANSE.equals(genre);
  }

  // La page ne donne le code postal que de sa propre salle.
  private static String codePostalDeLaSalle(
      final String codePostalDeLaPage, final String nomDeLaPage, final String nomDeLaFiche) {
    return nomDeLaPage == null || memeNom(nomDeLaPage, nomDeLaFiche) ? codePostalDeLaPage : null;
  }

  // Identifiant de salle : nom normalisé, comme les salles d'Allmol.
  private static String identifiantSalle(final LieuSite lieu) {
    return "placeminute:" + Normalisation.normaliserTexte(lieu.nom());
  }

  private static boolean adresseDeLHote(final String adresse) {
    return adresse.startsWith("/") && !adresse.startsWith("//");
  }

  private static String nomDeLaPage(final Document document) {
    final Element titre = document.selectFirst("h1");
    return titre == null ? null : titre.text();
  }

  // Le code postal de la page n'est que celui de sa propre salle.
  private static boolean memeNom(final String nomDeLaPage, final String nomDeLaFiche) {
    return Normalisation.normaliserTexte(nomDeLaPage)
        .equals(Normalisation.normaliserTexte(nomDeLaFiche));
  }

  // Le code postal figure sous le titre « Adresse » de la page de la salle.
  private static String codePostalDeLaPage(final Document document) {
    final Element adresse = document.selectFirst("h2:containsOwn(Adresse) + p");
    if (adresse == null) {
      return null;
    }
    final Matcher code = CODE_POSTAL.matcher(adresse.text());
    return code.find() ? code.group(1) : null;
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
