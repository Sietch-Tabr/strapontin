import {
  computed,
  onMounted,
  onUnmounted,
  ref,
  shallowRef,
  reactive,
} from "vue";
import { appelApi, lireJson } from "../utils/api.js";
import { etatRecherche } from "../utils/consigneRecherche.js";
import { derniereSeulement } from "../utils/derniereSeulement.js";

/// Liste suivie et recherche des pages Artistes et Salles.
/// @param adresse point d'accès de la liste, qui accepte `?q=`
export function useRechercheSuivis(adresse) {
  const donnees = shallowRef(null);
  const q = ref("");
  const qSoumis = ref("");
  const erreur = ref("");
  const chargement = ref(true);
  const echec = ref(false);
  const enRecherche = ref(false);
  const etat = computed(() => etatRecherche(q.value));
  const controleur = new AbortController();
  onUnmounted(() => controleur.abort());

  async function charger(recherche = "") {
    const params =
      recherche.trim().length >= 2 ? "?q=" + encodeURIComponent(recherche) : "";
    const rep = await appelApi(adresse + params, {
      signal: controleur.signal,
    });
    if (!rep.ok) {
      const refus = await lireJson(rep).catch(() => ({}));
      throw new Error(refus.erreur ?? "");
    }
    echec.value = false;
    return lireJson(rep);
  }

  const derniereRecherche = derniereSeulement(charger);

  async function initialiser() {
    chargement.value = true;
    echec.value = false;
    try {
      donnees.value = await charger();
    } catch (e) {
      if (e.name !== "AbortError") echec.value = true;
    } finally {
      chargement.value = false;
    }
  }

  async function rechercher() {
    erreur.value = "";
    enRecherche.value = true;
    try {
      qSoumis.value = q.value;
      const reponse = await derniereRecherche(q.value);
      if (!reponse) return;
      donnees.value = reponse.resultat;
      enRecherche.value = false;
    } catch (e) {
      if (e.name === "AbortError") return;
      enRecherche.value = false;
      erreur.value =
        e.message ||
        "Impossible de rechercher. Vérifiez votre connexion et réessayez.";
    }
  }

  onMounted(initialiser);

  return {
    donnees,
    q,
    qSoumis,
    statut: reactive({
      chargement,
      echec,
      enRecherche,
      erreur,
      onReessayer: initialiser,
    }),
    etat,
    controleur,
    charger,
    rechercher,
  };
}
