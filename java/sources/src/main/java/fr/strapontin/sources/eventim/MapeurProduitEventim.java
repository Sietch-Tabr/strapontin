/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.sources.eventim;

import fr.strapontin.core.ConcertBrut;
import fr.strapontin.core.Hommage;
import fr.strapontin.core.IdentifiantLieuEventim;
import fr.strapontin.core.JsonExterne;
import fr.strapontin.core.Normalisation;
import fr.strapontin.core.PositionLieu;
import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Mappe un produit Eventim brut (JSON désérialisé) vers un [ConcertBrut] —
 * extrait de {@link EventimSource} pour séparer le parsing/mapping JSON de la
 * logique du client HTTP.
 */
final class MapeurProduitEventim {

  private static final Logger LOG = LoggerFactory.getLogger(MapeurProduitEventim.class);
  private static final String CLE_NOM = "name";
  private static final String DEPT_PARIS = "75";
  private static final String VILLE_PARIS = "Paris";
  private static final String SEPARATEUR_NOM_SALLE = " - ";
  // « Paris 07 » : arrondissement accolé par Eventim, jamais par Ticketmaster.
  private static final Pattern VILLE_ARRONDISSEMENT =
      Pattern.compile("^(Paris|Lyon|Marseille) \\d{1,2}$", Pattern.CASE_INSENSITIVE);
  // Signalée une fois par démarrage, sinon répétée à chaque produit du lieu.
  private static final Set<String> SALLES_VILLE_NON_CORRIGEE = ConcurrentHashMap.newKeySet();

  private MapeurProduitEventim() {}

  /**
   * Corrige « Paris 07 » en « Paris », et une salle taguée Paris hors 75
   * (commune extraite du nom "Nom - Commune").
   * @param ville ville brute renvoyée par Eventim
   * @param dept département dérivé du code postal, peut être null
   * @param salle nom de la salle, source alternative de la commune
   * @return ville corrigée, l'originale si cohérente, null sinon
   */
  /* package-private : appelé par EventimSource (même package). */
  static String corrigerVilleEventim(final String ville, final String dept, final String salle) {
    if (ville == null) {
      return null;
    }
    final Matcher arrondissement = VILLE_ARRONDISSEMENT.matcher(ville.strip());
    if (arrondissement.matches()) {
      return arrondissement.group(1);
    }
    if (dept == null) {
      return ville;
    }
    if (DEPT_PARIS.equals(dept) || !VILLE_PARIS.equalsIgnoreCase(ville.trim())) {
      return ville;
    }

    final int idx = salle.lastIndexOf(SEPARATEUR_NOM_SALLE);
    if (idx > 0) {
      final String commune = salle.substring(idx + SEPARATEUR_NOM_SALLE.length()).strip();
      if (!commune.isBlank()) {
        return commune;
      }
    }

    if (SALLES_VILLE_NON_CORRIGEE.add(salle)) {
      LOG.info(
          "Eventim ville incohérente non corrigée salle={} dept={} ville={}", salle, dept, ville);
    }
    return null;
  }

  /**
   * Parse une date ISO 8601 Eventim et extrait la date et l'heure locales.
   *
   * <p>L'heure "00:00" est considérée comme absente (minuit par défaut).
   *
   * @param dateStr chaîne de date ISO 8601
   * @return tableau à deux éléments : [date (yyyy-MM-dd), heure (HH:mm) ou null]
   */
  /* package-private : appelé par EventimSource (même package). */
  static String[] parseDateEventim(final String dateStr) {
    Objects.requireNonNull(dateStr, "dateStr");
    final String datePart = LocalDate.parse(dateStr.split("T", 2)[0]).toString();
    final int tIndex = dateStr.indexOf('T');
    if (tIndex == -1) {
      return new String[] {datePart, null};
    }
    final String heurePart = dateStr.substring(tIndex + 1, Math.min(tIndex + 6, dateStr.length()));
    final String heure = "00:00".equals(heurePart) ? null : heurePart;
    return new String[] {datePart, heure};
  }

  /**
   * Extrait l'artiste d'un titre Eventim ("Artiste - Tournée"/"Artiste :
   * Spectacle") — normalise les espaces insécables/fines autour du
   * séparateur (détail : CLAUDE.md, Dédoublonnage inter-sources).
   * @param titre titre de l'événement Eventim
   * @return nom de l'artiste extrait, ou le titre complet si non trouvé ou si
   *     le titre annonce un hommage
   */
  /* package-private : appelé par EventimSource (même package). */
  static String extraireNomArtiste(final String titre) {
    Objects.requireNonNull(titre, "titre");
    if (Hommage.estHommage(titre)) {
      // « System of a Down - Live Tribute by … » n'est pas System of a Down.
      return titre;
    }
    final String titreNormalise = titre.replace('\u00A0', ' ').replace('\u202F', ' ');
    for (final String sep : new String[] {" - ", " : "}) {
      final int idx = titreNormalise.indexOf(sep);
      if (idx > 0) {
        return titreNormalise.substring(0, idx).strip();
      }
    }
    return titre;
  }

  /**
   * Mappe un produit Eventim brut (JSON désérialisé) vers un ConcertBrut.
   * @param produit produit Eventim sous forme de Map imbriquée
   * @param artisteFallback nom recherché (fetchArtiste), null sinon
   * @param artisteSourceId identifiant préfixé (ex. "eventim:12345"), null
   *     si inconnu (fetch région ou salle)
   * @return concert extrait, ou null si invalide ou hors de France
   */
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  /* package-private : appelé par EventimSource (même package). */
  // Frontière d'une API externe : repli journalisé, cycle non interrompu.
  static ConcertBrut mapper(
      final Map<String, Object> produit,
      final String artisteFallback,
      final String artisteSourceId) {
    try {
      final Map<String, Object> liveEnt = extraireLiveEntertainment(produit);
      final String dateStr = (String) liveEnt.get("startDate");
      if (dateStr == null) {
        return null;
      }

      final String titre = (String) produit.get(CLE_NOM);
      if (titre == null) {
        return null;
      }

      final String[] datHeure = parseDateEventim(dateStr);
      final Map<String, Object> location = JsonExterne.tableOuNull(liveEnt.get("location"));
      // L'application ne couvre que la France : Eventim publie aussi les lieux voisins.
      if (TitreDuLieu.estHorsDeFrance(location)) {
        return null;
      }
      final String artiste =
          artisteFallback != null
              ? InvitesEventim.principalDuPlateau(
                  titre, produit.get("attractions"), artisteFallback)
              : InvitesEventim.principalDuTitre(
                  titre,
                  produit.get("attractions"),
                  TitreDuLieu.artisteHorsNomDuLieu(extraireNomArtiste(titre), location, produit));
      // L'identifiant source est celui de l'artiste recherché : il ne suit
      // pas un autre principal.
      final String sourceId = Objects.equals(artiste, artisteFallback) ? artisteSourceId : null;
      return construireConcertEventim(
          produit,
          location,
          artiste,
          datHeure[0],
          datHeure[1],
          sourceId,
          PassEventim.finDePass(liveEnt, datHeure[0], datHeure[1]));
    } catch (Exception e) {
      LOG.warn("erreur parsing produit Eventim", e);
      return null;
    }
  }

  private static Map<String, Object> extraireLiveEntertainment(final Map<String, Object> produit) {
    final Map<String, Object> typeAttributes =
        JsonExterne.tableOuNull(produit.get("typeAttributes"));
    if (typeAttributes == null) {
      return Map.of();
    }
    final Map<String, Object> liveEntertainment =
        JsonExterne.tableOuNull(typeAttributes.get("liveEntertainment"));
    return liveEntertainment != null ? liveEntertainment : Map.of();
  }

  /* package-private : appelé aussi par ProduitsDeLArtiste (même package). */
  static String extraireUrlProduit(final Map<String, Object> produit) {
    final String lienDirect = (String) produit.get("link");
    if (lienDirect != null && lienDirect.startsWith("http")) {
      return lienDirect;
    }
    final Map<String, Object> urlObj = JsonExterne.tableOuNull(produit.get("url"));
    if (urlObj != null && urlObj.get("domain") != null && urlObj.get("path") != null) {
      return urlObj.get("domain") + (String) urlObj.get("path");
    }
    return null;
  }

  /**
   * Extrait le lieu d'un produit Eventim (libellé, ville, coordonnées), avec
   * le même identifiant interne que celui du concert correspondant.
   * @param produit produit Eventim sous forme de Map imbriquée
   * @return lieu, ou null si le produit n'en porte pas d'exploitable
   */
  /* package-private : appelé par EventimSource (même package). */
  // Frontière d'une API externe : repli journalisé, cycle non interrompu.
  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  static LieuEventim extraireLieu(final Map<String, Object> produit) {
    try {
      if (!(extraireLiveEntertainment(produit).get("location") instanceof Map<?, ?> location)
          || !(location.get(CLE_NOM) instanceof String libelle)) {
        return null;
      }
      final String salleNorm =
          Normalisation.normaliserTexte(Normalisation.normaliserCasse(libelle));
      if (salleNorm.isBlank()) {
        return null;
      }
      final PositionLieu position = extrairePosition(location);
      return new LieuEventim(
          IdentifiantLieuEventim.calculer(salleNorm, position.codePostal()),
          libelle,
          location.get("city") instanceof String ville ? ville : null,
          position.latitude(),
          position.longitude());
    } catch (Exception e) {
      LOG.warn("lieu Eventim illisible : {}", e.getMessage());
      return null;
    }
  }

  private static ConcertBrut construireConcertEventim(
      final Map<String, Object> produit,
      final Map<String, Object> location,
      final String artiste,
      final String date,
      final String heure,
      final String artisteSourceId,
      final String finDePass) {
    final Map<String, Object> lieu = location != null ? location : Map.of();
    final String salle =
        lieu.get(CLE_NOM) != null
            ? Normalisation.normaliserCasse((String) lieu.get(CLE_NOM))
            : "Salle inconnue";
    String ville = (String) lieu.get("city");
    final String dept = Normalisation.extraireDeptFrancais((String) lieu.get("postalCode"));
    ville = corrigerVilleEventim(ville, dept, salle);

    final String url = extraireUrlProduit(produit);
    // inStock=false mêle concerts complets et préventes, indistinguables via
    // l'API Eventim : seul le statut explicite Cancelled est retenu.
    final String statut =
        "Cancelled".equalsIgnoreCase((String) produit.get("status")) ? "cancelled" : null;
    // Eventim n'expose pas de venueId stable : identifiant interne tiré du nom
    // normalisé et du code postal (IdentifiantLieuEventim).
    final PositionLieu position = extrairePosition(location);
    final String salleSourceId =
        "Salle inconnue".equals(salle) ? null : identifiantLieu(salle, position.codePostal());
    return ConcertBrut.nouveau()
        .artiste(artiste)
        .date(date)
        .heure(heure)
        .salle(salle)
        .ville(ville)
        .dept(dept)
        .url(url)
        .source("eventim")
        .statut(statut)
        .finDePass(finDePass)
        .salleSourceId(salleSourceId)
        .artisteSourceId(artisteSourceId)
        .position(position)
        .artistesInvites(
            InvitesEventim.depuis(
                (String) produit.get(CLE_NOM), produit.get("attractions"), artiste))
        .construire();
  }

  /* package-private : même identifiant pour un produit et pour le nom d'un lieu. */
  static String identifiantLieu(final String nom, final String codePostal) {
    final String norme = Normalisation.normaliserTexte(Normalisation.normaliserCasse(nom));
    return norme.isBlank() ? null : "eventim:" + IdentifiantLieuEventim.calculer(norme, codePostal);
  }

  private static PositionLieu extrairePosition(final Map<?, ?> location) {
    if (location == null) {
      return PositionLieu.INCONNUE;
    }
    final Map<?, ?> geo =
        location.get("geoLocation") instanceof Map<?, ?> coordonnees ? coordonnees : Map.of();
    return PositionLieu.depuis(
        geo.get("latitude"), geo.get("longitude"), location.get("postalCode"));
  }
}
