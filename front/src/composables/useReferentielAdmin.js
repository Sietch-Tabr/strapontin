import { pageVidee } from "../utils/pageVidee.js";
import { appelApi, lireJson } from "../utils/api.js";
import { ref, shallowRef, reactive, onMounted, onUnmounted } from "vue";
import { useToasts } from "./useToasts.js";
import { useDialog } from "./useDialog.js";

/// Logique partagée des onglets admin Référentiel artistes/salles : pagination,
/// sélection pour fusion, édition du nom affiché, réinitialisation d'enrichissement.
///
/// @param endpoint       segment d'URL REST (`artistes` ou `salles`)
/// @param cleListe       clé JSON de la liste paginée dans la réponse (`artistes` ou `salles`)
/// @param cleTotal       clé JSON du total dans la réponse (`totalArtistes` ou `totalSalles`)
/// @param messageFusionne message de succès de fusion (accord grammatical propre à l'entité)
/// @param libellePluriel  libellé pluriel pour les messages génériques (`artistes`/`salles`)
/// @param filtresExtra    callback retournant les filtres additionnels propres au composant
///                        appelant (ex. ville/dept pour les salles)
/// @param rechercheInitiale nom recherché à l'ouverture (lien depuis « À traiter »)
export function useReferentielAdmin({
  endpoint,
  cleListe,
  cleTotal,
  messageFusionne,
  libellePluriel,
  filtresExtra = () => ({}),
  rechercheInitiale = "",
}) {
  const { afficherToast } = useToasts();

  const chargement = ref(true);
  const echec = ref(false);
  const items = shallowRef([]);
  const page = ref(0);
  const totalPages = ref(1);
  const total = ref(0);
  const filtreNom = ref(rechercheInitiale);
  const filtreStatut = ref("");
  const filtreWikidataManquant = ref(false);
  const selection = reactive([]);

  const {
    dialogRef: dialogEditionRef,
    ouvrir: ouvrirDialogEdition,
    fermer: fermerEdition,
  } = useDialog();
  // plusieursScenes : null pour un artiste (sans objet), booléen pour une salle.
  const edition = reactive({
    id: null,
    nomAffiche: "",
    nomAfficheInitial: "",
    nomOriginal: "",
    plusieursScenes: null,
    plusieursScenesInitial: null,
  });
  const enCoursEdition = ref(false);

  const {
    dialogRef: dialogFusionRef,
    ouvrir: ouvrirDialogFusion,
    fermer: fermerFusion,
  } = useDialog();
  const itemA = ref(null);
  const itemB = ref(null);
  const cibleChoisie = ref(null);
  const enCoursFusion = ref(false);

  // controleur : durée de vie du composant, pour les mutations ponctuelles ci-dessous
  // (édition/réinitialisation/fusion), jamais rappelées en rafale contrairement à charger().
  const controleur = new AbortController();
  // controleurActuel est recréé à chaque charger() : un changement rapide de page ou de filtre
  // annule la requête précédente, sinon deux réponses s'appliqueraient dans le désordre.
  let controleurActuel = null;

  async function charger() {
    controleurActuel?.abort();
    const controleurCourant = new AbortController();
    controleurActuel = controleurCourant;

    chargement.value = true;
    echec.value = false;
    try {
      const params = new URLSearchParams();
      params.set("page", page.value);
      if (filtreNom.value) params.set("nom", filtreNom.value);
      if (filtreStatut.value) params.set("statut", filtreStatut.value);
      if (filtreWikidataManquant.value) params.set("wikidataManquant", "true");
      for (const [cle, valeur] of Object.entries(filtresExtra())) {
        if (valeur) params.set(cle, valeur);
      }

      const rep = await appelApi(`/api/admin/${endpoint}?${params}`, {
        signal: controleurCourant.signal,
      });
      if (!rep.ok) throw new Error();
      const data = await lireJson(rep);
      items.value = data[cleListe] ?? [];
      page.value = data.page ?? 0;
      totalPages.value = data.totalPages ?? 1;
      total.value = data[cleTotal] ?? 0;
      const precedente = pageVidee(
        items.value.length,
        page.value,
        totalPages.value,
      );
      if (precedente !== null) {
        page.value = precedente;
        return charger();
      }
    } catch (e) {
      if (e.name === "AbortError") return;
      echec.value = true;
    } finally {
      if (controleurActuel === controleurCourant) chargement.value = false;
    }
  }

  // La sélection (UUID) ne référence que la page courante : sans réinitialisation, ouvrirFusion()
  // cherchait un UUID absent et ouvrait un dialog de fusion vide.
  function reinitialiserSelectionSiNonVide() {
    if (selection.length > 0) {
      selection.splice(0, selection.length);
      afficherToast(
        "Sélection réinitialisée (changement de page ou de filtre).",
        "avertissement",
      );
    }
  }

  function rechargerPage0() {
    page.value = 0;
    reinitialiserSelectionSiNonVide();
    charger();
  }

  function allerPage(n) {
    page.value = Math.max(0, Math.min(n, totalPages.value - 1));
    reinitialiserSelectionSiNonVide();
    charger();
  }

  function basculerSelection(id) {
    const index = selection.indexOf(id);
    if (index !== -1) {
      selection.splice(index, 1);
    } else if (selection.length < 2) {
      selection.push(id);
    } else {
      afficherToast(
        `Sélectionnez au maximum 2 ${libellePluriel} pour une fusion.`,
        "avertissement",
      );
    }
  }

  function ouvrirEdition(item) {
    edition.id = item.id;
    edition.nomAffiche = item.nomAffiche ?? "";
    edition.nomAfficheInitial = item.nomAffiche ?? "";
    edition.nomOriginal = item.nom;
    edition.plusieursScenesInitial =
      endpoint === "salles" ? Boolean(item.plusieursScenes) : null;
    edition.plusieursScenes = edition.plusieursScenesInitial;
    ouvrirDialogEdition();
  }

  async function sauvegarderEdition() {
    if (enCoursEdition.value) return;
    enCoursEdition.value = true;
    let nomEnregistre = false;
    try {
      // Le nom n'est envoyé que s'il a changé : sinon un appel superflu part.
      const nomChange =
        (edition.nomAffiche || "") !== edition.nomAfficheInitial;
      if (nomChange) {
        const rep = await appelApi(`/api/admin/${endpoint}/${edition.id}`, {
          method: "PATCH",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ nomAffiche: edition.nomAffiche || null }),
          signal: controleur.signal,
        });
        if (!rep.ok) {
          afficherToast("Impossible de mettre à jour la fiche.", "erreur");
          return;
        }
        nomEnregistre = true;
        edition.nomAfficheInitial = edition.nomAffiche || "";
      }
      const echangeAvecServeur =
        nomEnregistre ||
        edition.plusieursScenes !== edition.plusieursScenesInitial;
      if (await sauvegarderPlusieursScenes()) {
        fermerEdition();
        if (echangeAvecServeur) {
          afficherToast("Modifications enregistrées.", "succes");
          await charger();
        } else {
          afficherToast("Aucune modification à enregistrer.", "info");
        }
      } else {
        afficherToast(
          nomEnregistre
            ? "Le nom est enregistré, mais l'indicateur plusieurs scènes ne l'a pas été."
            : "Impossible de mettre à jour la fiche.",
          "erreur",
        );
        if (nomEnregistre) await charger();
      }
    } catch (e) {
      if (e.name !== "AbortError") {
        afficherToast(
          "Impossible d'enregistrer la fiche. Vérifiez votre connexion et réessayez.",
          "erreur",
        );
        if (nomEnregistre) await charger();
      }
    } finally {
      enCoursEdition.value = false;
    }
  }

  // Salles seulement : l'indicateur n'est envoyé que s'il a changé.
  async function sauvegarderPlusieursScenes() {
    if (edition.plusieursScenes === edition.plusieursScenesInitial) return true;
    const rep = await appelApi(
      `/api/admin/${endpoint}/${edition.id}/plusieurs-scenes`,
      {
        method: "PATCH",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ plusieursScenes: edition.plusieursScenes }),
        signal: controleur.signal,
      },
    );
    return rep.ok;
  }

  async function reinitialiserEnrichissement(item) {
    try {
      const rep = await appelApi(
        `/api/admin/${endpoint}/${item.id}/reinitialiser-enrichissement`,
        {
          method: "POST",
          signal: controleur.signal,
        },
      );
      if (rep.ok) {
        afficherToast(
          "Enrichissement réinitialisé — redécouverte au prochain cycle.",
          "succes",
        );
        await charger();
      } else {
        afficherToast(
          "Impossible de réinitialiser l'enrichissement.",
          "erreur",
        );
      }
    } catch (e) {
      if (e.name !== "AbortError")
        afficherToast(
          "Impossible de réinitialiser l'enrichissement. Vérifiez votre connexion et réessayez.",
          "erreur",
        );
    }
  }

  function ouvrirFusion() {
    if (selection.length !== 2) return;
    itemA.value = items.value.find((i) => i.id === selection[0]);
    itemB.value = items.value.find((i) => i.id === selection[1]);
    cibleChoisie.value = null;
    ouvrirDialogFusion();
  }

  async function confirmerFusion() {
    if (!cibleChoisie.value || enCoursFusion.value) return;
    const cible = cibleChoisie.value;
    const source = cible === itemA.value.id ? itemB.value.id : itemA.value.id;
    enCoursFusion.value = true;
    try {
      const rep = await appelApi(
        `/api/admin/${endpoint}/${source}/fusionner/${cible}`,
        {
          method: "POST",
          signal: controleur.signal,
        },
      );
      if (rep.ok) {
        fermerFusion();
        afficherToast(messageFusionne, "succes");
        selection.splice(0, selection.length);
        await charger();
      } else {
        const data = await lireJson(rep);
        afficherToast(
          data.erreur || "Impossible de fusionner les fiches.",
          "erreur",
        );
      }
    } catch (e) {
      if (e.name !== "AbortError")
        afficherToast(
          "Impossible de fusionner les fiches. Vérifiez votre connexion et réessayez.",
          "erreur",
        );
    } finally {
      enCoursFusion.value = false;
    }
  }

  onMounted(charger);
  onUnmounted(() => {
    controleur.abort();
    controleurActuel?.abort();
  });

  return {
    chargement,
    echec,
    items,
    page,
    totalPages,
    total,
    filtreNom,
    filtreStatut,
    filtreWikidataManquant,
    selection,
    dialogEditionRef,
    edition,
    enCoursEdition,
    dialogFusionRef,
    itemA,
    itemB,
    cibleChoisie,
    enCoursFusion,
    charger,
    rechargerPage0,
    allerPage,
    basculerSelection,
    ouvrirEdition,
    sauvegarderEdition,
    reinitialiserEnrichissement,
    ouvrirFusion,
    confirmerFusion,
    fermerEdition,
    fermerFusion,
  };
}
