/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.web.admin;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Nom et explication de chaque type de signalement, pour qu'une ligne de
 * l'onglet « À traiter » se comprenne sans connaissance technique.
 * @since 3.0.2
 * @author Kwaite
 */
public final class CatalogueSignalements {

  private static final Map<String, TypeSignalement> TYPES = new LinkedHashMap<>();

  /**
   * Description d'un type de signalement.
   * @param explication ce que signifie le signalement et comment le traiter
   * @param actions actions offertes, dans l'ordre d'affichage
   * @param fermeture quand il se referme seul, {@code null} s'il attend une décision
   */
  public record TypeSignalement(
      String type, String libelle, String explication, List<String> actions, String fermeture) {
    /** Copie la liste : l'appelant garde la sienne. */
    public TypeSignalement {
      actions = List.copyOf(actions);
    }
  }

  static {
    ajouter(
        "contamination_salle",
        "Salle mélangeant plusieurs lieux",
        "Des lieux sources aux noms différents sont rattachés à cette salle. Répartir la salle si"
            + " ce sont des lieux distincts, sinon déclarer un faux positif.");
    ajouter(
        "dispersion_sources_salle",
        "Lieux sources éloignés",
        "Les lieux sources de cette salle sont dans des quartiers ou des villes différents :"
            + " répartir la salle entre les lieux réels.");
    ajouter(
        "salle_multi_departements",
        "Concerts sur plusieurs départements",
        "Des concerts de départements différents sont rattachés à cette salle : répartir la"
            + " salle entre les lieux réels.");
    ajouter(
        "salle_suivie_contaminee",
        "Salle contaminée suivie",
        "Des utilisateurs suivent cette salle signalée contaminée : à traiter en priorité.");
    ajouter(
        "doublon_salle",
        "Doublon de salle probable",
        "Deux salles semblent désigner le même lieu : les comparer puis les fusionner, ou les"
            + " déclarer distinctes.");
    ajouter(
        "meme_lieu_salles",
        "Deux salles au même endroit",
        "Deux salles ont des lieux sources à la même position : les comparer puis les fusionner"
            + " si c'est le même lieu, sinon écarter l'anomalie.");
    ajouter(
        "position_wikidata_incoherente",
        "Wikidata d'un homonyme",
        "L'élément Wikidata de cette salle est situé loin de ses lieux sources. Ouvrir"
            + " l'élément : s'il désigne bien la salle, le confirmer ; sinon l'écarter, il ne lui"
            + " sera plus rattaché.");
    ajouter(
        "position_hors_departement",
        "Salle hors de son département",
        "La position de cette salle est loin de son département : corriger la position ou le"
            + " département.");
    ajouter(
        "position_source_eloignee",
        "Position de source éloignée de Wikidata",
        "La position de la salle, publiée par une billetterie, est à plus d'un kilomètre de son"
            + " élément Wikidata. Ouvrir l'élément : s'il désigne bien la salle, aligner sa"
            + " position ; sinon l'écarter.");
    ajouter(
        "produit_prestation_visible",
        "Prestation prise pour un concert",
        "Une fiche à venir porte l'adresse d'une prestation, d'une hospitalité ou d'un accès"
            + " prioritaire : le filtre des sources ne connaît pas encore ce libellé.");
    ajouter(
        "fusion_nocturne_repetee",
        "Fiche recréée puis refusionnée chaque nuit",
        "Une billetterie republie cette fiche sous une autre date, heure ou salle ; la nuit, le"
            + " doublon est réuni à la fiche d'origine. Aucune donnée affichée n'est fausse.");
    ajouter(
        "ville_salle_divergente",
        "Ville de la salle contredite par sa position",
        "La position de cette salle tombe dans une autre commune que celle que nomment ses"
            + " concerts : retenir l'une des deux.");
    ajouter(
        "necessite_intervention",
        "Artiste Ticketmaster douteux",
        "Le nom de l'artiste chez Ticketmaster ne correspond plus à l'artiste suivi : corriger son"
            + " identifiant ou accepter ce nom.");
    ajouter(
        "date_festival_ecartee",
        "Date de festival attribuée à tort",
        "Ce concert vient d'un produit Eventim qui n'est plus retenu pour cet artiste (soirée"
            + " d'un festival où il ne joue pas) : masquer la fiche si le programme le confirme.");
    ajouter(
        "date_origine_report",
        "Date d'origine d'un report encore affichée",
        "Ticketmaster a déplacé ce concert, une autre billetterie publie encore la date"
            + " d'origine : masquer la fiche, ou la maintenir si les deux dates sont réelles.");
    ajouter(
        "concert_double_salles_distinctes",
        "Concert en double sur deux salles distinctes",
        "Le même concert existe sur deux salles déclarées distinctes : masquer la fiche si le"
            + " concert a lieu dans l'autre salle.");
    ajouter(
        "creneau_double_meme_source",
        "Deux fiches au même créneau",
        "Deux fiches de la même billetterie occupent la même salle au même créneau : masquer"
            + " celle en trop, ou déclarer que la salle a plusieurs scènes.");
    ajouter(
        "seance_site_et_billetterie",
        "Séance du site de la salle et d'une billetterie",
        "Le site de la salle et une billetterie publient chacun une séance au même créneau,"
            + " sous des intitulés différents : masquer celle en trop, ou maintenir les deux si"
            + " ce sont deux spectacles.");
    ajouter(
        "produit_eventim_double",
        "Un produit Eventim sur deux fiches",
        "Le même produit Eventim est porté par deux fiches du même jour dans la même salle :"
            + " masquer celle en trop, ou maintenir les deux si ce sont deux séances.");
    ajouter(
        "cle_normalisee_lettre_perdue",
        "Nom amputé d'une lettre",
        "Le nom de cette fiche contient une lettre que l'application ne sait pas encore"
            + " convertir : deux graphies du même titre ne se rapprochent plus.");
    ajouter(
        "salle_sans_departement",
        "Salle sans département",
        "Cette salle a des concerts à venir mais aucun département : personne ne la retrouve"
            + " par département. Renseigner sa position ou son département.");
    ajouter(
        "salle_sans_ville",
        "Salle sans commune",
        "Cette salle a des concerts à venir mais aucune commune : leurs fiches s'affichent sans"
            + " ville. Renseigner la commune.");
    ajouter(
        "salle_sans_position",
        "Salle sans position",
        "Cette salle a des concerts à venir mais aucune position, et la recherche automatique"
            + " ne l'a pas trouvée. Choisir une adresse proposée ou saisir la position.");
    ajouter(
        "fiches_figees",
        "Fiches à venir sans mise à jour",
        "Des fiches à venir n'ont été relues par aucune collecte depuis deux semaines, sans que"
            + " leur billetterie ait dit ne plus les vendre.");
    ajouter(
        "salle_fiches_en_absence",
        "Salle dont plusieurs fiches ne sont plus renvoyées",
        "Au moins trois fiches à venir de cette salle ne sont plus renvoyées par leur"
            + " billetterie. Les annuler si elles n'ont plus lieu, les maintenir si la salle vend"
            + " désormais elle-même.");
    ajouter(
        "departement_sans_concert",
        "Département sans concert",
        "Aucun concert à venir dans ce département : aucune de nos billetteries n'y programme."
            + " Écarter l'anomalie une fois l'absence de couverture reconnue ; elle reviendra si"
            + " le département retrouve des concerts puis les perd.");
    ajouter(
        "notifications_non_envoyees",
        "Notifications non envoyées",
        "Des concerts n'ont pas été notifiés à ce compte alors que son email ou un appareil est"
            + " joignable : l'onglet Journaux en donne la raison. La date est celle du plus"
            + " ancien concert en attente.");
    ajouter(
        "sessions_sans_appareil",
        "Sessions sans appareil",
        "Des sessions connectées n'ont pas d'appareil enregistré et n'apparaissent pas dans la"
            + " gestion des appareils.");
    ajouter(
        "sessions_anonymes_nombreuses",
        "Sessions anonymes nombreuses",
        "Des accès non authentifiés laissent des sessions en base : un contrôle de la"
            + " configuration de sécurité a sauté.");
    ajouter(
        "comptes_incoherents",
        "Comptes incohérents",
        "Un compte activé n'a pas d'identifiant de connexion unique haché en bcrypt.");
    ajouter(
        "secret_totp_non_chiffre",
        "Secret TOTP non chiffré",
        "Le secret du second facteur d'un compte est stocké en clair ou illisible : redémarrer"
            + " le site le chiffre ; s'il reste illisible, le compte doit réactiver son second"
            + " facteur.");
    ajouter(
        "identifiant_externe_autre_artiste",
        "Identifiant externe d'un autre artiste",
        "L'identifiant enregistré chez une billetterie désigne un autre artiste que celui suivi"
            + " : le corriger depuis la fiche de l'artiste.");
    ajouter(
        "seance_dans_deux_salles",
        "Même séance publiée deux fois",
        "Un même artiste est déclaré le même jour, à des heures proches, dans deux salles d'une"
            + " même commune ou deux fois dans la même : une séance déplacée est peut-être restée"
            + " publiée. Masquer la fiche en trop, ou maintenir les deux.");
    ajouter(
        "fiche_suivie_en_absence",
        "Fiche suivie que sa billetterie ne renvoie plus",
        "Une séance à venir, suivie par des utilisateurs, n'est plus renvoyée par sa"
            + " billetterie depuis environ deux jours. Vérifier sur le site de la salle, puis"
            + " l'annuler ou la maintenir.");
    ajouter(
        "hommage_rattache_artiste",
        "Hommage rattaché à l'artiste imité",
        "L'adresse de la séance annonce un hommage (tribute) mais la fiche est rattachée à"
            + " l'artiste imité, dont les abonnés seraient prévenus à tort : masquer la fiche.");
    ajouter(
        "annulation_une_billetterie",
        "Annulation vue par une seule billetterie",
        "Une séance à venir est annulée par une billetterie alors qu'une autre la présente"
            + " encore : vérifier sur le site de la salle, puis l'annuler ou la maintenir.");
    ajouter(
        "plateau_identique_jours_voisins",
        "Même plateau sur deux jours voisins",
        "Deux fiches du même artiste dans la même salle, à des jours voisins, portent la même"
            + " distribution : un billet d'un jour de festival donne le programme complet."
            + " Masquer la fiche du jour où l'artiste ne joue pas.");
    ajouter(
        "envois_push_en_panne",
        "Envois push en panne",
        "Tous les envois vers un même service de notification échouent depuis plusieurs jours :"
            + " aucun appareil n'est retiré tant que la panne dure.");
    ajouter(
        "orphelins_fk",
        "Références orphelines",
        "Des lignes référencent une salle, un artiste ou un concert supprimé.");
    ajouter(
        "migration_flyway_echec",
        "Migration en échec",
        "Une migration de base de données a échoué : vérifier le dernier déploiement.");
    ajouter(
        "identifiant_externe_duplique",
        "Identifiant externe dupliqué",
        "Un même identifiant Wikidata ou Deezer est porté par plusieurs salles ou artistes.");
    ajouter(
        "incoherence_dept_salle",
        "Département de salle incohérent",
        "Le département de la salle diffère de celui de la majorité de ses concerts : corriger"
            + " le département.");
    ajouter(
        "cycle_salle_parent",
        "Hiérarchie de salles en boucle",
        "Une salle est indirectement sa propre sous-salle.");
    ajouter(
        "evenement_orphelin_ancien",
        "Concert sans salle ni artiste",
        "Un concert n'est rattaché ni à une salle ni à un artiste depuis 14 jours : masquer la"
            + " fiche si elle est erronée.");
    ajouter(
        "chute_resultats_salle",
        "Chute de concerts d'un lieu",
        "Un lieu renvoie brutalement beaucoup moins de concerts : billetterie changée ou lieu"
            + " renommé chez la source.");
    ajouter(
        "collision_wikidata_salle",
        "Wikidata partagé par deux salles",
        "Deux salles se voient attribuer le même élément Wikidata sans être assez proches pour"
            + " être réunies. Ouvrir l'élément : s'il désigne le même lieu, comparer et fusionner"
            + " ; sinon écarter l'élément de cette salle.");
    ajouter(
        "collision_wikidata_artiste",
        "Wikidata partagé par deux artistes",
        "Deux artistes se voient attribuer le même élément Wikidata : doublon ou homonyme.");
    ajouter(
        "wikidata_ambiguite",
        "Wikidata ambigu",
        "Plusieurs éléments Wikidata correspondent : aucun n'a été retenu automatiquement.");
    ajouter(
        "wikidata_coordonnees_divergentes",
        "Coordonnées Wikidata divergentes",
        "Un élément Wikidata au nom de la salle a été laissé de côté, car sa position s'écarte"
            + " de celle de la salle. L'ouvrir : si c'est bien la salle, le confirmer ; sinon"
            + " l'écarter.");
    ajouter(
        "artistes_meme_nom_sans_espaces",
        "Artistes au même nom, à l'espace près",
        "Deux artistes ne diffèrent que par les espaces de leur nom (« Krash Karma » et «"
            + " Krashkarma ») : les fusionner depuis la fiche de l'artiste, ou écarter"
            + " l'anomalie.");
    ajouter(
        "source_orpheline",
        "Source sans concert",
        "Un identifiant source n'a jamais produit de concert : le corriger depuis la fiche, ou"
            + " écarter l'anomalie si le lieu n'a rien à l'affiche.");
  }

  private CatalogueSignalements() {}

  private static void ajouter(final String type, final String libelle, final String explication) {
    TYPES.put(
        type,
        new TypeSignalement(
            type,
            libelle,
            explication,
            ActionsSignalement.actions(type),
            ActionsSignalement.fermeture(type)));
  }

  /**
   * @return tous les types décrits
   */
  public static List<TypeSignalement> tous() {
    return List.copyOf(TYPES.values());
  }

  /**
   * @param type identifiant technique
   * @return true si le type est décrit
   */
  public static boolean estDecrit(final String type) {
    return TYPES.containsKey(type);
  }
}
