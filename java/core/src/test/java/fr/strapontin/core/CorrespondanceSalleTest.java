/*
 * Strapontin — concert finder
 * Copyright (C) 2025-2026 Kwaite
 */
package fr.strapontin.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Tests unitaires de {@link CorrespondanceSalle#estDoublonSalle}.
 *
 * <p>Noms passés déjà normalisés ({@link Normalisation#normaliserTexte}), comme les consommateurs
 * réels.
 *
 * @since 2.7.2
 *
 * @author Kwaite
 */
class CorrespondanceSalleTest {

  // --- Faux positifs pivot confirmés, devant devenir false après l'exclusion des
  // mots-types génériques ---

  // Eventim suffixe ses lieux de l'arrondissement : « paris » ne doit pas rapprocher deux
  // lieux parisiens distincts, ni empêcher de reconnaître le même lieu.
  @Test
  void estDoublonSalle_suffixeArrondissementEventim_ignore() {
    assertFalse(
        CorrespondanceSalle.estDoublonSalle(
            "cathedrale americaine paris 08", "cathedrale notre dame de paris"));
    assertFalse(
        CorrespondanceSalle.estDoublonSalle(
            "bon secours eglise lutherienne paris 11",
            "eglise lutherienne de la trinite paris 13"));
    assertFalse(
        CorrespondanceSalle.estDoublonSalle(
            "theatre de la bastille paris 11", "opera bastille paris 12"));
    assertFalse(
        CorrespondanceSalle.estDoublonSalle(
            "la divine comedie paris 09", "la comedie bastille paris"));
    assertTrue(CorrespondanceSalle.estDoublonSalle("petit bain paris 13", "petit bain"));
    assertTrue(
        CorrespondanceSalle.estDoublonSalle("elysee montmartre paris 18", "elysee montmartre"));
  }

  @Test
  void estDoublonSalle_theatresParisiensDistinctsPartageantLeMotTheatre_retourneFalse() {
    assertFalse(
        CorrespondanceSalle.estDoublonSalle(
            "theatre rive gauche paris 14", "theatre le bout paris 09"));
  }

  @Test
  void estDoublonSalle_chateauxDistinctsPartageantLeMotChateau_retourneFalse() {
    assertFalse(
        CorrespondanceSalle.estDoublonSalle(
            "carre d argent pont chateau", "chateau de sollies pont"));
  }

  // --- Limites connues (documentées, pas des régressions) ---

  /**
   * "Casino - Barriere" Toulouse/Lille : contrairement à theatre/chateau ci-dessus, ce cas
   * ne passe pas par le critère pivot — les deux noms bruts ("Casino - Barriere" dans les deux
   * villes, seule la localisation des concerts diffère) sont déjà quasi identiques textuellement
   * (Levenshtein ≥ 0.75, critère 1), indépendamment de tout mot-type générique. L'exclusion des
   * mots génériques ne peut rien y faire ; c'est le filtre dept qui protège ce cas dans le flux
   * réel (Toulouse=31, Lille=59, départements distincts).
   */
  @Test
  void estDoublonSalle_casinosDeVillesDifferentesTextesQuasiIdentiques_resteTrueSansFiltreDept() {
    assertTrue(
        CorrespondanceSalle.estDoublonSalle("casino barriere toulouse", "casino barriere lille"));
  }

  /**
   * "Centre des Congrès Angers"/"Jonzac" : le token "des" gonfle le Jaccard à 0.6 (> 0.5) sans
   * passer par le pivot, donc true pour cette fonction pure. Le flux réel est protégé en amont par
   * le filtre de département (49 contre 17, filtré en SQL).
   */
  @Test
  void estDoublonSalle_centresDeCongresDeptDistinctsAvecToken_desPartage_resteTrueSansFiltreDept() {
    assertTrue(
        CorrespondanceSalle.estDoublonSalle(
            "centre des congres angers", "centre des congres jonzac"));
  }

  // "Le Rockstore Montpellier"/"Le Corum - Montpellier" : la ville accolée en fin des deux noms
  // ne sert plus de pivot, ces deux salles d'un même département restent distinctes.
  @Test
  void estDoublonSalle_sallesMontpellieraisesDistinctesPartageantLeNomDeVille_retourneFalse() {
    assertFalse(
        CorrespondanceSalle.estDoublonSalle("le rockstore montpellier", "le corum montpellier"));
  }

  // --- Non-régression : cas légitimes déjà documentés, doivent rester true ---

  @Test
  void estDoublonSalle_variantesKursaalBesancon_resteTrue() {
    // variante Eventim "Grand Kursaal"/"Kursaal Besançon" — pivot "kursaal" (7 car.),
    // pas un mot-type générique, ne doit pas être affecté par l'exclusion.
    assertTrue(CorrespondanceSalle.estDoublonSalle("grand kursaal", "kursaal besancon"));
  }

  @Test
  void estDoublonSalle_zenithParisLaVillette_resteTrue() {
    assertTrue(
        CorrespondanceSalle.estDoublonSalle(
            "zenith paris la villette", "zenith de paris la villette"));
  }

  @Test
  void estDoublonSalle_olympiaApostropheOuEspace_resteTrue() {
    // "l olympia" (apostrophe substituée par un espace) vs "olympia" seul.
    assertTrue(CorrespondanceSalle.estDoublonSalle("l olympia", "olympia"));
  }

  @Test
  void estDoublonSalle_olympiaSansApostropheOmiseParUneSource_resteTrue() {
    // critère d'égalité sans espaces — "lolympia" (apostrophe totalement omise) vs
    // "l olympia" (apostrophe substituée par un espace).
    assertTrue(CorrespondanceSalle.estDoublonSalle("lolympia", "l olympia"));
  }

  @Test
  void estDoublonSalle_villesDistinctesAvecMemeMotTypeZenith_retourneFalse() {
    // Non-régression générale : "zenith" (6 car., sous LONGUEUR_MIN_PIVOT=7) ne doit de toute
    // façon jamais suffire seul comme pivot entre deux villes différentes.
    assertFalse(CorrespondanceSalle.estDoublonSalle("zenith bordeaux", "zenith caen"));
  }

  // --- Mots-types génériques exclus du Jaccard/pivot, pas seulement du pivot ---

  /**
   * Reste vrai via le critère Levenshtein (containment), indépendant des mots-types génériques —
   * même limite connue que "casino barriere"/"centre des congres" plus haut, protégée par le
   * filtre dept en amont plutôt que par cette fonction seule.
   */
  @Test
  void estDoublonSalle_theatresAntiquesDeVillesDifferentes_resteTrueLimiteConnue() {
    assertTrue(
        CorrespondanceSalle.estDoublonSalle("theatre antique orange", "theatre antique vienne"));
  }

  @Test
  void estDoublonSalle_parcsExpositionsDeVillesDifferentes_retourneFalse() {
    assertFalse(
        CorrespondanceSalle.estDoublonSalle(
            "forum du parc des expositions", "parc des expositions juraparc"));
  }

  @Test
  void estDoublonSalle_palaisDesCongresDeVillesDifferentes_retourneFalse() {
    assertFalse(
        CorrespondanceSalle.estDoublonSalle(
            "palais des congres", "palais des congres la baule escoublac"));
  }

  // Même limite connue que theatresAntiques ci-dessus : le containment de préfixe l'emporte
  // indépendamment de l'exclusion "municipal" (qui neutralise bien le pivot).
  @Test
  void estDoublonSalle_theatresMunicipauxDeVillesDifferentes_resteTrueLimiteConnue() {
    assertTrue(
        CorrespondanceSalle.estDoublonSalle("theatre municipal", "theatre municipal jean alary"));
  }

  @Test
  void estDoublonSalle_coliseesDeVillesDifferentes_retourneFalse() {
    assertFalse(CorrespondanceSalle.estDoublonSalle("le colisee roubaix", "le colisee chartres"));
  }

  // --- Containment de tokens partiel asymétrique : mot inséré au milieu d'un token ---

  @Test
  void estDoublonSalle_motInsereAuMilieuDUnToken_retourneTrue() {
    // "hotels" concaténé sans espace forme un unique token "accorhotels", jamais égal ni partagé
    // avec "accor" — échappe aux quatre autres critères.
    assertTrue(CorrespondanceSalle.estDoublonSalle("accor arena", "accorhotels arena"));
  }

  @Test
  void estDoublonSalle_containmentPartielSansAucunTokenSpecifiquePartage_retourneFalse() {
    assertFalse(CorrespondanceSalle.estDoublonSalle("accor arena", "zenith bordeaux"));
  }

  /**
   * Régression : "lessaion" (Eventim, apostrophe omise dans "L'Essaion") contient
   * trivialement l'article "les" — sans garde de longueur côté nom long, ce token de 3 caractères
   * validait un containment entre deux salles parisiennes réelles et distinctes.
   */
  @Test
  void estDoublonSalle_articleCourtIssuDUnNomMalDesapostrophe_retourneFalse() {
    assertFalse(
        CorrespondanceSalle.estDoublonSalle(
            "les trois baudets paris 18", "theatre de lessaion paris 04"));
  }

  // --- Containment partiel : garde-fou sur le nombre de tokens spécifiques (pas bruts) ---

  /**
   * "Casino de Paris" ne conserve qu'un seul token spécifique ("paris") une fois "casino" retiré
   * comme mot-type générique — ce token unique, un simple nom de ville, ne doit jamais suffire
   * seul à faire matcher un lieu totalement sans rapport au seul motif qu'il contient aussi
   * "paris" comme token (arrondissement/ville partagés par des dizaines de salles distinctes).
   */
  @Test
  void estDoublonSalle_casinoDeParisEtTheatreSansRapportPartageantLeToken_paris_retourneFalse() {
    assertFalse(
        CorrespondanceSalle.estDoublonSalle("casino de paris", "theatre rive gauche paris 14"));
  }

  @Test
  void estDoublonSalle_casinoDeParisEtParvisEgliseSansRapport_retourneFalse() {
    assertFalse(
        CorrespondanceSalle.estDoublonSalle(
            "casino de paris", "parvis eglise saint germain paris 06"));
  }

  @Test
  void estDoublonSalle_casinoDeParisEtCathedraleAmericaineSansRapport_retourneFalse() {
    assertFalse(
        CorrespondanceSalle.estDoublonSalle("casino de paris", "cathedrale americaine paris 08"));
  }

  @Test
  void estDoublonSalle_casinoDeParisEtCathedraleNotreDameSansRapport_retourneFalse() {
    assertFalse(
        CorrespondanceSalle.estDoublonSalle("casino de paris", "cathedrale notre dame de paris"));
  }

  @Test
  void estDoublonSalle_casinoDeParisEtSunsetSunsideSansRapport_retourneFalse() {
    assertFalse(CorrespondanceSalle.estDoublonSalle("casino de paris", "sunset sunside paris 01"));
  }

  /**
   * Non-régression : le vrai Casino de Paris reste bien détecté comme doublon de lui-même via un
   * autre critère (containment de caractères, critère 1) — le garde-fou ajouté ne doit affaiblir
   * que le containment de tokens spécifiques, pas les autres critères.
   */
  @Test
  void estDoublonSalle_casinoDeParisEtLuiMemeAvecSuffixeArrondissement_resteTrue() {
    assertTrue(CorrespondanceSalle.estDoublonSalle("casino de paris", "casino de paris paris 09"));
  }

  // --- pivotAutorise=false : critère pivot désactivé (adjectif générique sans localisation) ---

  @Test
  void estDoublonSalle_pivotAutorise_adjectifGeneriqueCommun_resteTrue() {
    // "nouvelle" (8 car., ≥ seuil pivot 7) déclenche le critère pivot par défaut — comportement
    // inchangé tant que pivotAutorise n'est pas explicitement désactivé.
    assertTrue(CorrespondanceSalle.estDoublonSalle("la nouvelle vague", "la nouvelle republique"));
  }

  @Test
  void estDoublonSalle_pivotInterdit_adjectifGeneriqueCommun_retourneFalse() {
    // "La Nouvelle Vague" (Saint-Malo) ne doit pas être confondue avec "La Nouvelle République"
    // (un journal) sur le seul pivot "nouvelle" — aucune donnée de localisation pour trancher.
    assertFalse(
        CorrespondanceSalle.estDoublonSalle("la nouvelle vague", "la nouvelle republique", false));
  }

  @Test
  void estDoublonSalle_pivotInterdit_autresCriteresResteInchanges() {
    // Le retrait du critère pivot ne doit affaiblir aucun des quatre autres critères.
    assertTrue(CorrespondanceSalle.estDoublonSalle("grand kursaal", "kursaal besancon", true));
    assertFalse(CorrespondanceSalle.estDoublonSalle("grand kursaal", "kursaal besancon", false));
    assertTrue(CorrespondanceSalle.estDoublonSalle("l olympia", "olympia", false));
    assertFalse(CorrespondanceSalle.estDoublonSalle("zenith bordeaux", "zenith caen", false));
  }

  @Test
  void estDoublonSalle_containmentInterdit_prefixeStrictSansLocalisation_retourneFalse() {
    // "la prade" (Pradines) préfixe strict de "la pradella" (localité catalane)
    // : le containment seul ne suffit pas sans localisation indépendante.
    assertFalse(CorrespondanceSalle.estDoublonSalle("la prade", "la pradella", false));
  }

  @Test
  void estDoublonSalle_containmentAutorise_prefixeStrict_resteTrue() {
    // Comportement inchangé quand pivotAutorise vaut true (défaut, réconciliation intra-lot).
    assertTrue(CorrespondanceSalle.estDoublonSalle("la prade", "la pradella"));
  }

  // --- "eglise"/"saint" génériques : deux édifices religieux distincts sans rapport ---

  @Test
  void estDoublonSalle_eglisesParisiennesDistinctesPartageantEgliseSaint_retourneFalse() {
    assertFalse(
        CorrespondanceSalle.estDoublonSalle(
            "eglise saint ephrem paris 05", "eglise saint eustache de paris"));
  }

  @Test
  void estDoublonSalle_eglisesSaintPaulEtSaintLouisSansRapport_retourneFalse() {
    assertFalse(
        CorrespondanceSalle.estDoublonSalle(
            "eglise saint paul saint louis", "eglise saint louis en l ile"));
  }

  // --- "chapelle" générique : deux lieux parisiens distincts (prod) ---

  @Test
  void estDoublonSalle_sainteChapelleEtChapelleSaintSymphorienSansRapport_retourneFalse() {
    assertFalse(CorrespondanceSalle.estDoublonSalle("sainte chapelle", "chapelle st symphorien"));
  }

  @Test
  void estDoublonSalle_laSainteChapelleParis01EtSainteChapelle_containmentRestePositif() {
    // Le vrai match légitime (nom Eventim contenant le nom TM court) passe par
    // le containment de caractères, avant tout calcul de tokens.
    assertTrue(
        CorrespondanceSalle.estDoublonSalle("la sainte chapelle paris 01", "sainte chapelle"));
  }

  // --- qualificatifsDivergents : complexe multi-salles (La Seine Musicale) ---

  @Test
  void qualificatifsDivergents_qualificatifsDistinctsMemeComplexe_retourneTrue() {
    assertTrue(
        QualificatifSalle.qualificatifsDivergents(
            "La Seine Musicale - Grande Seine", "Seine Musicale - Auditorium P.devedjian"));
  }

  @Test
  void qualificatifsDivergents_memeQualificatif_retourneFalse() {
    assertFalse(
        QualificatifSalle.qualificatifsDivergents(
            "La Seine Musicale - Grande Seine", "Seine Musicale - Grande Seine"));
  }

  @Test
  void qualificatifsDivergents_unSeulNomQualifie_retourneFalse() {
    assertFalse(
        QualificatifSalle.qualificatifsDivergents("La Seine Musicale - Grande Seine", "Zenith"));
  }

  @Test
  void qualificatifsDivergents_aucunQualificatif_retourneFalse() {
    assertFalse(QualificatifSalle.qualificatifsDivergents("Zenith Paris", "Zenith de Paris"));
  }

  @Test
  void extraireBase_nomQualifie_retourneLaPartieComplexe() {
    assertEquals(
        "La Seine Musicale", QualificatifSalle.extraireBase("La Seine Musicale - Grande Seine"));
  }

  // « Th du Rond Point -Salle Jean Tardieu » (Eventim et Ticketmaster).
  @Test
  void extraireBase_tiretAccoleAuQualificatifEtAbreviation_retourneLeComplexe() {
    assertEquals(
        "Théâtre du Rond Point",
        QualificatifSalle.extraireBase("Th du Rond Point -Salle Jean Tardieu"));
  }

  @Test
  void extraireBase_tiretInterieurAuNom_retourneNull() {
    assertNull(QualificatifSalle.extraireBase("Église Saint-Louis-en-l'Île"));
  }

  @Test
  void extraireBase_nomSansQualificatif_retourneNull() {
    assertNull(QualificatifSalle.extraireBase("Zenith Paris"));
  }

  // --- Pivot sur un nom réduit à un seul token spécifique (quartier, ville) ---

  // Cas réels relevés en production : un nom réduit au seul pivot après retrait des mots-types
  // valait pour tout lieu contenant ce pivot comme simple nom de quartier ou de ville.
  @Test
  void estDoublonSalle_pivotQuartierSeulTokenSpecifique_retourneFalse() {
    assertFalse(
        CorrespondanceSalle.estDoublonSalle(
            "theatre de poche montparnasse paris", "theatre montparnasse"));
    assertFalse(
        CorrespondanceSalle.estDoublonSalle("theatre montparnasse", "la gaite montparnasse"));
  }

  @Test
  void estDoublonSalle_pivotVilleSeulPointCommun_retourneFalse() {
    assertFalse(
        CorrespondanceSalle.estDoublonSalle(
            "zenith toulouse metropole", "casino barriere toulouse"));
    assertFalse(
        CorrespondanceSalle.estDoublonSalle("la condition publique roubaix", "le colisee roubaix"));
  }

  // Le suffixe de ville d'un même nom reste couvert par le containment de caractères.
  @Test
  void estDoublonSalle_memeNomAvecVilleEnSuffixe_resteTrue() {
    assertTrue(CorrespondanceSalle.estDoublonSalle("theatre mogador", "theatre mogador paris"));
  }

  // La ville accolée par la source (fin commune) ne sert plus de pivot : L'Empreinte et
  // l'Espace Prévert sont deux lieux de Savigny-le-Temple.
  @Test
  void estDoublonSalle_lieuxDistinctsDUneMemeVilleAccolee_retourneFalse() {
    assertFalse(
        CorrespondanceSalle.estDoublonSalle(
            "lempreinte savigny le temple cedex", "espace prevert savigny le temple"));
    assertFalse(CorrespondanceSalle.estDoublonSalle("kursaal besancon", "la rodia besancon"));
    assertFalse(
        CorrespondanceSalle.estDoublonSalle(
            "grande halle de la villette", "la petite halle de la villette"));
  }

  // « Comédie » ne rapproche pas seul deux théâtres, sans pour autant réduire un nom à sa ville.
  @Test
  void estDoublonSalle_theatresComedieDistincts_retourneFalse() {
    assertFalse(
        CorrespondanceSalle.estDoublonSalle("la comedie st michel paris 05", "comedie de paris"));
    assertFalse(CorrespondanceSalle.estDoublonSalle("casino de paris", "comedie de paris"));
    assertFalse(CorrespondanceSalle.estDoublonSalle("la comedie bastille paris", "opera bastille"));
  }

  // Un nom de quartier ne rapproche pas seul deux théâtres voisins.
  @Test
  void estDoublonSalle_memeQuartierSeulement_retourneFalse() {
    assertFalse(
        CorrespondanceSalle.estDoublonSalle("adn montmartre", "theatre montmartre galabru"));
    assertFalse(
        CorrespondanceSalle.estDoublonSalle("theatre montparnasse paris", "la gaite montparnasse"));
    assertTrue(
        CorrespondanceSalle.estDoublonSalle(
            "theatre de la gaite montparnasse paris 14", "la gaite montparnasse"));
  }

  @Test
  void estDoublonSalle_comedieEtTheatreDuMemeNom_retourneFalse() {
    final String comedie = "comedie des champs elysees paris";
    final String theatre = "theatre des champs elysees paris 08";

    assertFalse(CorrespondanceSalle.estDoublonSalle(comedie, theatre));
    assertFalse(CorrespondanceSalle.estDoublonSalle(theatre, comedie));
    assertFalse(CorrespondanceSalle.estDoublonSalleParMots(comedie, theatre));
    assertTrue(
        CorrespondanceSalle.estDoublonSalle("theatre comedie odeon lyon", "comedie odeon lyon"));
  }

  @Test
  void estDoublonSalle_memeComedieSousDeuxLibelles_resteTrue() {
    assertTrue(
        CorrespondanceSalle.estDoublonSalle("comedie de paris paris 09", "comedie de paris"));
  }

  // Un libellé « ville ville » répète un mot dans la fin commune des deux noms.
  @Test
  void estDoublonSalle_finCommuneAvecMotRepete_neLevePasEtRetourneFaux() {
    assertFalse(
        CorrespondanceSalle.estDoublonSalle(
            "centre evenementiel courbevoie courbevoie", "mairie courbevoie courbevoie"));
    assertFalse(
        CorrespondanceSalle.estDoublonSalle(
            "salle des fetes courbevoie courbevoie", "espace culturel courbevoie courbevoie"));
  }

  @Test
  void estDoublonSalle_deuxLieuxDUneCommuneComposee_nonRapproches() {
    assertFalse(
        CorrespondanceSalle.estDoublonSalle(
            "le potomak brie comte robert", "le safran brie comte robert brie comte robert"));
    assertFalse(
        CorrespondanceSalle.estDoublonSalle(
            "le potomak brie comte robert", "le safran brie comte robert"));
  }

  @Test
  void estDoublonSalle_memeLieuAvecOuSansCommuneRepetee_rapproches() {
    assertTrue(
        CorrespondanceSalle.estDoublonSalle(
            "le safran", "le safran brie comte robert brie comte robert"));
    assertTrue(
        CorrespondanceSalle.estDoublonSalle(
            "le safran brie comte robert", "le safran brie comte robert brie comte robert"));
  }
}
