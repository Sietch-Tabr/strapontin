/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Ce que l'administrateur peut faire d'un type de signalement : actions
 * offertes sur place, ou raison pour laquelle il se referme seul.
 * @since 3.2.9
 * @author Kwaite
 */
final class ActionsSignalement {

  /** Comparer, annuler, écarter ou garder les fiches concernées. */
  /* package-private : utilisé par les services de traitement (même package). */
  static final String FICHES = "fiches";

  /** Renseigner position, commune ou département. */
  /* package-private : utilisé par les recommandations (même package). */
  static final String LOCALISER = "localiser";

  /** Retenir l'une des deux communes en concurrence. */
  /* package-private : utilisé par les recommandations (même package). */
  static final String COMMUNE = "commune";

  /** Écarter l'élément Wikidata de la salle. */
  /* package-private : utilisé par les recommandations (même package). */
  static final String ECARTER_ELEMENT = "ecarterElement";

  /** Écarter le signalement avec un motif, sans rien corriger. */
  /* package-private : utilisé par SignalementsAdminService (même package). */
  static final String ECARTER = "ecarter";

  /** Aligner la position de la salle sur son élément Wikidata. */
  /* package-private : utilisé par ElementWikidataService (même package). */
  static final String ALIGNER = "aligner";

  /** Confirmer l'élément Wikidata de la salle. */
  /* package-private : utilisé par ElementWikidataService (même package). */
  static final String CONFIRMER_ELEMENT = "confirmerElement";

  /** Déclarer que la salle a plusieurs scènes. */
  /* package-private : utilisé par les recommandations (même package). */
  static final String PLUSIEURS_SCENES = "plusieursScenes";

  private static final String COMPARER = "comparer";
  private static final String REPARTIR = "repartir";
  private static final String VOIR_FICHE = "voirFiche";

  private static final Map<String, List<String>> ACTIONS_PAR_TYPE = new HashMap<>();
  private static final Map<String, String> FERMETURES = new HashMap<>();

  static {
    ACTIONS_PAR_TYPE.put("creneau_double_meme_source", List.of(FICHES, PLUSIEURS_SCENES, ECARTER));
    for (final String type :
        List.of(
            "seance_site_et_billetterie",
            "seance_dans_deux_salles",
            "produit_eventim_double",
            "date_festival_ecartee",
            "date_origine_report",
            "plateau_identique_jours_voisins",
            "salle_fiches_en_absence",
            "fiche_suivie_en_absence",
            "annulation_une_billetterie",
            "hommage_rattache_artiste",
            "evenement_orphelin_ancien",
            "concert_double_salles_distinctes")) {
      ACTIONS_PAR_TYPE.put(type, List.of(FICHES, ECARTER));
    }
    for (final String type :
        List.of(
            "salle_sans_position",
            "salle_sans_ville",
            "salle_sans_departement",
            "position_hors_departement",
            "incoherence_dept_salle")) {
      ACTIONS_PAR_TYPE.put(type, List.of(LOCALISER, VOIR_FICHE, ECARTER));
    }
    for (final String type :
        List.of(
            "dispersion_sources_salle", "salle_multi_departements", "salle_suivie_contaminee")) {
      ACTIONS_PAR_TYPE.put(type, List.of(REPARTIR, VOIR_FICHE, ECARTER));
    }
    for (final String type :
        List.of("position_wikidata_incoherente", "wikidata_coordonnees_divergentes")) {
      ACTIONS_PAR_TYPE.put(type, List.of(CONFIRMER_ELEMENT, ECARTER_ELEMENT, VOIR_FICHE, ECARTER));
    }
    for (final String type :
        List.of(
            "identifiant_externe_autre_artiste",
            "collision_wikidata_artiste",
            "wikidata_ambiguite",
            "artistes_meme_nom_sans_espaces",
            "identifiant_externe_duplique",
            "chute_resultats_salle",
            "source_orpheline",
            "cycle_salle_parent")) {
      ACTIONS_PAR_TYPE.put(type, List.of(VOIR_FICHE, ECARTER));
    }
    ACTIONS_PAR_TYPE.put(
        "ville_salle_divergente", List.of(COMMUNE, LOCALISER, VOIR_FICHE, ECARTER));
    ACTIONS_PAR_TYPE.put(
        "position_source_eloignee", List.of(ALIGNER, ECARTER_ELEMENT, VOIR_FICHE, ECARTER));
    ACTIONS_PAR_TYPE.put(
        "collision_wikidata_salle", List.of(COMPARER, ECARTER_ELEMENT, VOIR_FICHE, ECARTER));
    ACTIONS_PAR_TYPE.put("meme_lieu_salles", List.of(COMPARER, VOIR_FICHE, ECARTER));
    ACTIONS_PAR_TYPE.put("contamination_salle", List.of(REPARTIR, "fauxPositif", VOIR_FICHE));
    ACTIONS_PAR_TYPE.put("doublon_salle", List.of(COMPARER, "sallesDistinctes", VOIR_FICHE));
    ACTIONS_PAR_TYPE.put("necessite_intervention", List.of("ignorerEcart", VOIR_FICHE));

    FERMETURES.put(
        "produit_prestation_visible",
        "se referme dès que le filtre des sources écarte ce produit, ou une fois la date passée");
    FERMETURES.put(
        "fusion_nocturne_repetee",
        "se referme quand la fiche n'a plus été refusionnée trois nuits sur sept");
    FERMETURES.put("fiches_figees", "se referme dès qu'une collecte relit ces fiches");
    FERMETURES.put(
        "cle_normalisee_lettre_perdue",
        "se referme la nuit qui suit la livraison de la normalisation corrigée");
    FERMETURES.put("envois_push_en_panne", "se referme au premier envoi réussi");
    FERMETURES.put(
        "sessions_sans_appareil", "se referme à l'expiration des sessions, sous 30 jours au plus");
  }

  private ActionsSignalement() {}

  /**
   * @param type identifiant technique du signalement
   * @return actions offertes, dans l'ordre d'affichage ; vide s'il se referme seul
   */
  /* package-private : appelé par le catalogue (même package). */
  static List<String> actions(final String type) {
    return FERMETURES.containsKey(type)
        ? List.of()
        : ACTIONS_PAR_TYPE.getOrDefault(type, List.of(ECARTER));
  }

  /**
   * @param type identifiant technique du signalement
   * @return raison et échéance de la fermeture automatique, ou {@code null}
   */
  /* package-private : appelé par le catalogue (même package). */
  static String fermeture(final String type) {
    return FERMETURES.get(type);
  }

  /**
   * @return types qui n'attendent rien de l'administrateur
   */
  /* package-private : filtre de la liste (même package). */
  static Set<String> typesAutomatiques() {
    return Set.copyOf(FERMETURES.keySet());
  }

  /**
   * @param type identifiant technique du signalement
   * @param action code de l'action demandée
   * @return {@code true} si ce type offre cette action
   */
  /* package-private : contrôle des demandes (même package). */
  static boolean permet(final String type, final String action) {
    return actions(type).contains(action);
  }
}
