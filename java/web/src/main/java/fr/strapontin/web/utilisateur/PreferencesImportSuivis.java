/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.utilisateur;

import fr.strapontin.core.FiltreArtiste;
import fr.strapontin.core.Normalisation;
import fr.strapontin.web.ErreurMetier;
import fr.strapontin.web.artiste.ArtisteService;
import fr.strapontin.web.salle.SalleService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Import des artistes et des salles suivis d'un fichier de préférences, dans la
 * transaction de {@link PreferencesService#importer}.
 *
 * @since 3.2.7
 * @author Kwaite
 */
final class PreferencesImportSuivis {

  private static final int NOM_MAX = 200;
  // Le double des limites de suivi : au-delà, le fichier ne vient pas d'un export.
  private static final int ARTISTES_MAX = 1000;
  private static final int SALLES_MAX = 400;
  private static final String CLE_USER_ID = "userId";

  private final NamedParameterJdbcTemplate jdbc;
  private final ArtisteService artisteService;
  private final SalleService salleService;

  /* package-private : construit par PreferencesService. */
  PreferencesImportSuivis(
      final NamedParameterJdbcTemplate jdbc,
      final ArtisteService artisteService,
      final SalleService salleService) {
    this.jdbc = jdbc;
    this.artisteService = artisteService;
    this.salleService = salleService;
  }

  /* package-private : appelé avant toute écriture. */
  static void verifierVolume(final List<ArtisteExport> artistes, final List<SalleExport> salles) {
    if (artistes != null && artistes.size() > ARTISTES_MAX
        || salles != null && salles.size() > SALLES_MAX) {
      throw new ErreurMetier("Fichier trop volumineux : import refusé.");
    }
  }

  /**
   * résolution de l'UUID artiste via ArtisteService.resoudreArtisteId — même
   * dédup floue (CorrespondanceArtiste.estDoublonArtiste) que l'ajout
   * interactif, plutôt qu'un ON CONFLICT exact sur nom_norm qui créait un
   * doublon de référentiel pour une variante orthographique mineure (ex. "The
   * Rolling Stones" importé alors que "Rolling Stones" est déjà suivi).
   */
  /* package-private : appelé par PreferencesService. */
  int[] importerArtistes(final String userId, final List<ArtisteExport> artistes) {
    final int restant = Math.max(0, 500 - SuivisUtilisateur.nombreArtistes(jdbc, userId));
    int traites = 0;
    int inseres = 0;
    int rejetes = 0;
    for (final ArtisteExport a : artistes) {
      if (a == null || a.nom() == null || a.nom().isBlank() || a.nom().length() > NOM_MAX) {
        rejetes++;
        continue;
      }
      if (FiltreArtiste.estTribute(a.nom()) || Normalisation.normaliserTexte(a.nom()).isEmpty()) {
        rejetes++;
        continue;
      }
      if (inseres >= restant) {
        rejetes++;
        continue;
      }
      final String nomSaisi = a.nom().strip();
      final String normalise = Normalisation.normaliserTexte(nomSaisi);
      final UUID artisteId = artisteService.resoudreArtisteId(nomSaisi, normalise);
      // Un artiste déjà suivi n'entame pas la limite.
      inseres +=
          jdbc.update(
              """
              INSERT INTO user_artistes (user_id, artiste_affiche, artiste_id)
              VALUES (:userId, :nom, CAST(:artisteId AS uuid))
              ON CONFLICT (user_id, artiste_id) DO NOTHING
              """,
              Map.of(CLE_USER_ID, userId, "nom", nomSaisi, "artisteId", artisteId.toString()));
      traites++;
    }
    return new int[] {traites, rejetes};
  }

  /**
   * résolution de l'UUID salle via SalleService.resoudreSalleId — même dédup
   * floue (CorrespondanceSalle.estDoublonSalle) que l'ajout interactif, plutôt
   * qu'un ON CONFLICT exact sur salle_cle. Le salleId de l'export JSON n'est
   * volontairement pas utilisé pour retrouver une salle existante (comportement
   * inchangé) — le nom est toujours re-normalisé.
   */
  /* package-private : appelé par PreferencesService. */
  int[] importerSalles(
      final String userId, final List<SalleExport> salles, final List<UUID> ajoutees) {
    final int restant = Math.max(0, 200 - SuivisUtilisateur.nombreSalles(jdbc, userId));
    int traites = 0;
    int inseres = 0;
    int rejetes = 0;
    for (final SalleExport s : salles) {
      if (s == null) {
        rejetes++;
        continue;
      }
      final String nomSalle = nomDe(s);
      if (nomSalle == null) {
        rejetes++;
        continue;
      }
      final String salleCle = SalleService.normaliserSalleCle(nomSalle);
      if (salleCle.isEmpty()) {
        rejetes++;
        continue;
      }
      if (inseres >= restant) {
        rejetes++;
        continue;
      }
      final UUID salleId = salleService.resoudreSalleId(nomSalle, salleCle, null);
      final int ajout =
          jdbc.update(
              """
              INSERT INTO user_salles (user_id, salle_id)
              VALUES (:userId, CAST(:salleId AS uuid))
              ON CONFLICT (user_id, salle_id) DO NOTHING
              """,
              Map.of(CLE_USER_ID, userId, "salleId", salleId.toString()));
      if (ajout > 0) {
        ajoutees.add(salleId);
      }
      inseres += ajout;
      traites++;
    }
    return new int[] {traites, rejetes};
  }

  // Nom affiché, à défaut identifiant exporté ; null s'il est inexploitable.
  private static String nomDe(final SalleExport salle) {
    final String nom =
        salle.nom() != null && !salle.nom().isBlank() ? salle.nom().strip() : salle.salleId();
    return nom == null || nom.isBlank() || nom.length() > NOM_MAX ? null : nom;
  }
}
