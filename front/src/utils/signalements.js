/// Présentation des signalements de l'onglet « À traiter » : nature du problème en clair,
/// entité nommée et actions possibles sur place.

const LIBELLES_ENTITE = {
  salle: "Salle",
  artiste: "Artiste",
  utilisateur: "Utilisateur",
  evenement: "Concert",
  invariant: "Données",
};

// Libellé de chaque action que le serveur peut offrir.
const LIBELLES_ACTIONS = {
  fiches: "Comparer les fiches",
  plusieursScenes: "Plusieurs scènes",
  localiser: "Situer la salle",
  confirmerElement: "C'est bien la salle",
  ecarterElement: "Écarter l'élément",
  aligner: "Aligner sur Wikidata",
  comparer: "Comparer et fusionner",
  repartir: "Répartir les concerts",
  fauxPositif: "Faux positif",
  sallesDistinctes: "Salles distinctes",
  ignorerEcart: "Accepter le nom publié",
  voirFiche: "Voir la fiche",
  ecarter: "Écarter l'anomalie",
};

const DECISIONS_FICHES = {
  ECARTER: ["Masquer", "masquée"],
  ANNULER: ["Annoncer annulée", "annoncée annulée"],
  MAINTENIR: ["Maintenir", "maintenue"],
};

/// @param catalogue liste des types renvoyée par l'API
/// @param type      identifiant technique du signalement
/// @return entrée du catalogue ; l'identifiant sert de libellé si le type n'est pas décrit
export function decrireType(catalogue, type) {
  const entree = (catalogue ?? []).find((t) => t.type === type);
  return (
    entree ?? { libelle: type, explication: "", actions: [], fermeture: null }
  );
}

/// @param entite `{type, id, nom}` du signalement
/// @return libellé lisible : « Salle : Zénith de Paris », « Données » pour un contrôle global
export function libelleEntite(entite) {
  const genre = LIBELLES_ENTITE[entite?.type] ?? "Élément";
  return entite?.nom ? `${genre} : ${entite.nom}` : genre;
}

// Clés publiées par les contrôles dont la forme brute se lit mal.
const LIBELLES_DETAILS = {
  absencesMax: "absences au plus",
  annuleePar: "annulée par",
  artisteNorm: "artiste",
  autreArtiste: "autre artiste",
  codePostalPosition: "code postal de la position",
  codePostalSalle: "code postal de la salle",
  communeCalculee: "commune calculée",
  departement: "département",
  departements: "départements",
  dept: "département",
  distanceMetres: "distance (m)",
  ecartMetres: "écart (m)",
  encoreVuePar: "encore vendue par",
  identifiantExterne: "identifiant chez la source",
  intitules: "intitulés",
  libelleWikidata: "nom sur Wikidata",
  lieuxSources: "lieux des billetteries",
  motDePasseNonBcrypt: "mots de passe mal chiffrés",
  nb: "nombre",
  nbUtilisateurs: "utilisateurs",
  plusAncien: "plus ancien",
  positionPerimeePossible: "position peut-être périmée",
  precedent: "précédent",
  premiere: "première date",
  sansConcertDepuis: "sans concert depuis",
  sourceA: "première source",
  sourceB: "seconde source",
  wikidataId: "élément Wikidata",
};

/// Détails JSON d'un signalement en couples lisibles ; un texte non JSON est rendu tel quel.
/// @param details chaîne JSON, texte libre ou null
/// @return liste de `{cle, valeur, lien?}` ; `lien` est renseigné pour une URL ou un identifiant
///         d'élément Wikidata, que l'interface ouvre dans un nouvel onglet
export function formaterDetails(details) {
  if (!details) return [];
  let valeur;
  try {
    valeur = JSON.parse(details);
  } catch {
    return [{ cle: "", valeur: details }];
  }
  if (valeur === null || typeof valeur !== "object" || Array.isArray(valeur)) {
    return [{ cle: "", valeur: versTexte(valeur) }];
  }
  const lisibles = Object.entries(valeur).filter(([, v]) => !estInterne(v));
  return lisibles.map(([cle, v]) => {
    const couple = {
      cle:
        LIBELLES_DETAILS[cle] ??
        cle.replace(/([a-z])([A-Z])/g, "$1 $2").toLowerCase(),
      valeur: versTexte(v),
    };
    const lien = lienDeValeur(v);
    return lien ? { ...couple, lien } : couple;
  });
}

const MOTIF_UUID = /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i;

// Un identifiant interne ne dit rien à l'administrateur.
function estInterne(v) {
  return typeof v === "string" && MOTIF_UUID.test(v);
}

const MOTIF_URL = /^https?:\/\/\S+$/;
const MOTIF_ELEMENT_WIKIDATA = /^Q\d+$/;

// Seuls les schémas http(s) deviennent des liens : une valeur de signalement vient de sources
// externes et ne doit jamais produire un `javascript:`.
function lienDeValeur(v) {
  if (typeof v !== "string") return null;
  if (MOTIF_URL.test(v)) return v;
  if (MOTIF_ELEMENT_WIKIDATA.test(v))
    return `https://www.wikidata.org/wiki/${v}`;
  return null;
}

function versTexte(v) {
  if (Array.isArray(v)) return v.map(versTexte).join(", ");
  if (v !== null && typeof v === "object") return JSON.stringify(v);
  return String(v);
}

/// Actions offertes pour un signalement : celles de son type que ses données permettent.
/// @param signalement entrée renvoyée par l'API
/// @param type        entrée du catalogue
/// @return liste de `{code, libelle, valeur?}`, dans l'ordre d'affichage
export function actionsSignalement(signalement, type) {
  if (signalement.decision) {
    return [{ code: "annulerDecision", libelle: "Annuler la décision" }];
  }
  const entite = signalement.entite ?? {};
  const possibles = {
    comparer: Boolean(signalement.autreSalle) && entite.type === "salle",
    voirFiche: ["salle", "artiste"].includes(entite.type) && entite.nom,
    repartir: entite.type === "salle",
    localiser: entite.type === "salle",
  };
  const conseil = conseilSignalement(signalement.recommandation);
  const offertes = (type.actions ?? []).flatMap((code) => {
    if (code === "commune") return communes(signalement.details);
    return (possibles[code] ?? true)
      ? [{ code, libelle: LIBELLES_ACTIONS[code] ?? code }]
      : [];
  });
  // L'action conseillée a déjà son bouton.
  return offertes.filter(
    (a) => a.code !== conseil?.action || a.valeur !== conseil?.valeur,
  );
}

function communes(details) {
  const valeurs = lireObjet(details);
  return [valeurs.ville, valeurs.communeCalculee]
    .filter(Boolean)
    .map((ville) => ({
      code: "commune",
      libelle: `Retenir ${ville}`,
      valeur: ville,
    }));
}

function lireObjet(details) {
  try {
    return JSON.parse(details) ?? {};
  } catch {
    return {};
  }
}

/// @param recommandation `{action, valeurs, preuve}` renvoyée par l'API, ou null
/// @return `{action, valeur, libelle}` du bouton qui l'applique, ou null
export function conseilSignalement(recommandation) {
  if (!recommandation) return null;
  const { action, valeurs } = recommandation;
  if (action in DECISIONS_FICHES) {
    return {
      action: "deciderFiches",
      valeur: action,
      libelle: decisionFiches(action, valeurs.length).faire,
    };
  }
  return action === "commune"
    ? { action, valeur: valeurs[0], libelle: `Retenir ${valeurs[0]}` }
    : { action, valeur: undefined, libelle: LIBELLES_ACTIONS[action] };
}

/// @param decision `ECARTER`, `ANNULER` ou `MAINTENIR`
/// @param nombre   nombre de fiches concernées
/// @return `{faire, fait}` : libellé du bouton et message une fois appliquée
export function decisionFiches(decision, nombre) {
  const [verbe, participe] = DECISIONS_FICHES[decision];
  return nombre === 1
    ? { faire: `${verbe} : 1 fiche`, fait: `Fiche ${participe}.` }
    : {
        faire: `${verbe} : ${nombre} fiches`,
        fait: `${nombre} fiches ${participe.replace(/ée/g, "ées").replace("nue", "nues")}.`,
      };
}

/// @param fiche fiche comparée
/// @return « 04/01/2027 à 20:00 · Le Trianon · Paris »
export function formaterSeance(fiche) {
  const jour = fiche.date.split("-").reverse().join("/");
  const quand = fiche.heure
    ? `${jour} à ${fiche.heure.slice(0, 5)}`
    : `${jour}, heure inconnue`;
  return [quand, fiche.salle, fiche.ville].filter(Boolean).join(" · ");
}

/// @param fiche fiche comparée
/// @return dernière lecture par une billetterie, et absences constatées depuis
export function formaterLecture(fiche) {
  const lue = fiche.derniereLecture
    ? `Lue le ${new Date(fiche.derniereLecture).toLocaleDateString("fr-FR")}`
    : "Jamais lue";
  if (!(fiche.absences > 0)) return lue;
  return fiche.absences === 1
    ? `${lue}, absente de la dernière lecture`
    : `${lue}, absente des ${fiche.absences} dernières lectures`;
}

/// @param champs saisie, en texte
/// @return `{latitude, longitude}`, vide si rien n'est saisi, null si elle est incomplète
export function lirePosition(champs) {
  const saisies = [champs.latitude, champs.longitude].map((v) => v.trim());
  if (!saisies.some(Boolean)) return {};
  const [latitude, longitude] = saisies.map((v) =>
    v ? Number(v.replace(",", ".")) : NaN,
  );
  return Number.isNaN(latitude) || Number.isNaN(longitude)
    ? null
    : { latitude, longitude };
}

/// Valeurs du formulaire de situation qui diffèrent de celles enregistrées.
/// @param actuelle situation connue `{latitude, longitude, ville, dept}`
/// @param champs   saisie, en texte
/// @return corps à envoyer, ou null si rien ne change ou si la position est incomplète
export function situationModifiee(actuelle, champs) {
  const position = lirePosition(champs);
  if (position === null) return null;
  const { latitude, longitude } = position;
  const deplacee =
    latitude !== undefined &&
    (latitude !== actuelle.latitude || longitude !== actuelle.longitude);
  const demande = deplacee ? { ...position } : {};
  const ville = champs.ville.trim();
  if (ville && ville !== actuelle.ville) demande.ville = ville;
  const dept = champs.dept.trim().toUpperCase();
  if (dept && dept !== actuelle.dept) demande.dept = dept;
  return Object.keys(demande).length ? demande : null;
}
