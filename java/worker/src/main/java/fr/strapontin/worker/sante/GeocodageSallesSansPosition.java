/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.worker.sante;

import fr.strapontin.core.CorrespondanceSalle;
import fr.strapontin.core.Normalisation;
import fr.strapontin.sources.PositionDepartement;
import fr.strapontin.sources.enrichissement.ClientNominatim;
import fr.strapontin.worker.LogsAdminWorker;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Géocode, quelques salles par nuit, les salles sans position qui portent des
 * concerts à venir ; une position hors du département est écartée.
 *
 * @since 3.2.3
 * @author Kwaite
 */
@Service
public class GeocodageSallesSansPosition {

  private static final Logger LOG = LoggerFactory.getLogger(GeocodageSallesSansPosition.class);
  private static final int SALLES_PAR_NUIT = 20;
  private static final int JOURS_ENTRE_ESSAIS = 30;
  private static final String CLE_ID = "id";
  private static final int LONGUEUR_MIN_INCLUSION = 6;
  private static final Pattern THEATRE_INITIAL = Pattern.compile("(?i)^th(é|e)âtre\\s+");
  private static final Pattern NOM_DE_VOIE =
      Pattern.compile("^(rue|avenue|boulevard|place|impasse|allee|quai|chemin|route) ");
  private static final Pattern ELISION = Pattern.compile("\\b([dDlL])(?=[A-ZÀ-ÖØ-Þ][a-zà-öø-ÿ])");
  private static final Pattern QUALIFICATIF_SCENE =
      Pattern.compile("(?i)(\\s+-\\s+.*|\\s+(grande |petite )?salle\\b.*)$");

  private final NamedParameterJdbcTemplate jdbc;
  private final ClientNominatim nominatim;
  private final LogsAdminWorker logsAdminWorker;

  /**
   * @param jdbc accès JDBC
   * @param nominatim géocodage direct
   * @param logsAdminWorker trace de chaque position posée
   */
  public GeocodageSallesSansPosition(
      final NamedParameterJdbcTemplate jdbc,
      final ClientNominatim nominatim,
      final LogsAdminWorker logsAdminWorker) {
    this.jdbc = Objects.requireNonNull(jdbc);
    this.nominatim = Objects.requireNonNull(nominatim);
    this.logsAdminWorker = Objects.requireNonNull(logsAdminWorker);
  }

  /**
   * Géocode un lot de salles sans position, les plus chargées en concerts d'abord.
   * @return nombre de positions posées
   */
  public int geocoder() {
    final List<Map<String, Object>> salles =
        jdbc.queryForList(
            """
            SELECT s.id, s.nom, s.ville, s.dept
            FROM salles s
            WHERE (s.latitude IS NULL OR s.longitude IS NULL) AND s.dept IS NOT NULL
              AND (s.position_cherchee_le IS NULL
                   OR s.position_cherchee_le < now() - make_interval(days => :jours))
              AND EXISTS (SELECT 1 FROM evenements e
                          WHERE e.salle_id = s.id AND e.date >= CURRENT_DATE)
            ORDER BY s.position_cherchee_le NULLS FIRST,
                     (SELECT count(*) FROM evenements e
                       WHERE e.salle_id = s.id AND e.date >= CURRENT_DATE) DESC
            LIMIT :nombre
            """,
            Map.of("jours", JOURS_ENTRE_ESSAIS, "nombre", SALLES_PAR_NUIT));
    int posees = 0;
    for (final Map<String, Object> salle : salles) {
      final Issue issue = geocoder(salle);
      if (issue == Issue.INJOIGNABLE) {
        LOG.warn("Nominatim injoignable, géocodage des salles interrompu");
        break;
      }
      if (issue == Issue.POSEE) {
        posees++;
      }
      jdbc.update(
          "UPDATE salles SET position_cherchee_le = now() WHERE id = :id",
          Map.of(CLE_ID, salle.get(CLE_ID)));
    }
    if (!salles.isEmpty()) {
      LOG.info(
          "géocodage des salles sans position : {} posées sur {} essayées", posees, salles.size());
    }
    return posees;
  }

  /** Issue d'un essai ; une panne ne date pas l'essai. */
  private enum Issue {
    POSEE,
    INTROUVABLE,
    INJOIGNABLE
  }

  private Issue geocoder(final Map<String, Object> salle) {
    final String nom = (String) salle.get("nom");
    final String dept = (String) salle.get("dept");
    final String ville = (String) salle.get("ville");
    for (final String requete : requetes(nom, (String) salle.get("ville"))) {
      final ClientNominatim.ResultatRecherche resultat = nominatim.rechercherLieux(requete, null);
      if (!resultat.succes()) {
        return Issue.INJOIGNABLE;
      }
      final Optional<ClientNominatim.Coordonnees> position =
          resultat.lieux().stream()
              .filter(lieu -> lieu.nom() != null && memeLieu(nom, lieu.nom()))
              .filter(lieu -> memeCommune(ville, lieu))
              .map(ClientNominatim.LieuOsm::position)
              .filter(c -> PositionDepartement.plausible(dept, c.latitude(), c.longitude()))
              .findFirst();
      if (position.isPresent()) {
        return poser(salle, position.get()) ? Issue.POSEE : Issue.INTROUVABLE;
      }
    }
    return Issue.INTROUVABLE;
  }

  // Un homonyme d'une autre commune du même département ne localise pas la salle ;
  // sans commune connue d'un côté ou de l'autre, le lieu reste retenu.
  private static boolean memeCommune(final String ville, final ClientNominatim.LieuOsm lieu) {
    final String commune = lieu.etiquettes().get(ClientNominatim.ETIQUETTE_COMMUNE);
    if (ville == null || ville.isBlank() || commune == null) {
      return true;
    }
    return Normalisation.normaliserTexte(ville).equals(Normalisation.normaliserTexte(commune));
  }

  // Le nom publié garde « théâtre » que la fiche OSM omet : l'un contenu dans
  // l'autre sans espaces désigne le même lieu, pas une rue de même nom.
  private static boolean memeLieu(final String nomSalle, final String nomOsm) {
    final String salle = Normalisation.normaliserTexte(nomSalle);
    final String osm = Normalisation.normaliserTexte(nomOsm);
    if (NOM_DE_VOIE.matcher(osm).find()) {
      return false;
    }
    final String salleCollee = salle.replace(" ", "");
    final String osmCollee = osm.replace(" ", "");
    final boolean salleCourte = salleCollee.length() <= osmCollee.length();
    final String court = salleCourte ? salleCollee : osmCollee;
    final String plusLong = salleCourte ? osmCollee : salleCollee;
    return CorrespondanceSalle.estDoublonSalle(salle, osm)
        || (court.length() >= LONGUEUR_MIN_INCLUSION && plusLong.contains(court));
  }

  private boolean poser(
      final Map<String, Object> salle, final ClientNominatim.Coordonnees position) {
    final int modifiees =
        jdbc.update(
            """
            UPDATE salles SET latitude = :latitude, longitude = :longitude,
                   origine_position = 'geocodage'
            WHERE id = :id AND (latitude IS NULL OR longitude IS NULL)
            """,
            Map.of(
                "latitude",
                position.latitude(),
                "longitude",
                position.longitude(),
                CLE_ID,
                salle.get(CLE_ID)));
    if (modifiees > 0) {
      logsAdminWorker.inserer(
          "info",
          "reconciliation-nocturne",
          "Position de la salle « " + salle.get("nom") + " » trouvée par géocodage",
          Map.of("salleId", ((UUID) salle.get(CLE_ID)).toString()));
    }
    return modifiees > 0;
  }

  // Nominatim exige l'apostrophe que le nom publié a perdue (« dAmélie ») et
  // échoue avec un code postal : nom et commune, élision rétablie, sans scène.
  private static Set<String> requetes(final String nom, final String ville) {
    final String suffixe = ville != null ? " " + ville : "";
    final String elision = ELISION.matcher(nom).replaceAll("$1'");
    final Set<String> requetes = new LinkedHashSet<>();
    requetes.add(nom + suffixe);
    requetes.add(elision + suffixe);
    final String sansScene = QUALIFICATIF_SCENE.matcher(elision).replaceAll("");
    requetes.add(sansScene + suffixe);
    requetes.add(THEATRE_INITIAL.matcher(sansScene).replaceAll("") + suffixe);
    return requetes;
  }
}
