import { computed, onUnmounted, ref, shallowRef } from "vue";
import { appelApi, lireJson } from "../utils/api.js";
import { etatRecherche } from "../utils/consigneRecherche.js";
import { derniereSeulement } from "../utils/derniereSeulement.js";
import { useToasts } from "./useToasts.js";

/// Liste suivie et recherche des pages Artistes et Salles.
/// @param adresse point d'accès de la liste, qui accepte `?q=`
export function useRechercheSuivis(adresse) {
  const { afficherToast } = useToasts();
  const donnees = shallowRef(null);
  const q = ref("");
  const qSoumis = ref("");
  const erreur = ref("");
  const etat = computed(() => etatRecherche(q.value));
  const controleur = new AbortController();
  onUnmounted(() => controleur.abort());

  async function charger(recherche = "") {
    const params =
      recherche.trim().length >= 2 ? "?q=" + encodeURIComponent(recherche) : "";
    const rep = await appelApi(adresse + params, {
      signal: controleur.signal,
    });
    if (!rep.ok) throw new Error();
    return lireJson(rep);
  }

  const derniereRecherche = derniereSeulement(charger);

  async function rechercher() {
    erreur.value = "";
    try {
      qSoumis.value = q.value;
      const reponse = await derniereRecherche(q.value);
      if (reponse) donnees.value = reponse.resultat;
    } catch (e) {
      if (e.name === "AbortError") return;
      afficherToast("Impossible de rechercher.", "erreur");
    }
  }

  return {
    donnees,
    q,
    qSoumis,
    erreur,
    etat,
    controleur,
    charger,
    rechercher,
  };
}
