import { onUnmounted, ref, shallowRef } from "vue";
import { useDialog } from "./useDialog.js";
import { appelApi, lireJson } from "../utils/api.js";

/// Dialogue qui traite un signalement : ouverture, lecture de ses données, envoi d'une décision.
/// Une réponse tardive ne touche jamais le signalement ouvert entre-temps.
/// @param envoyer  `(chemin, message, corps)` → vrai si le serveur a accepté la décision
/// @param chemin   suite de l'adresse à lire à l'ouverture, absente s'il n'y a rien à lire
/// @param recevoir `(donnees, signalement)`, appelée avec les données lues
export function useDialogueSignalement(envoyer, chemin, recevoir) {
  const { dialogRef, ouvrir: ouvrirDialog, fermer } = useDialog();
  const signalement = shallowRef(null);
  const chargement = ref(false);
  const echec = ref(false);
  const enCours = ref(false);
  let controleur = null;

  function ouvrir(cible) {
    signalement.value = cible;
    enCours.value = false;
    ouvrirDialog();
    if (chemin) charger();
  }

  async function charger() {
    controleur?.abort();
    const courant = new AbortController();
    controleur = courant;
    chargement.value = true;
    echec.value = false;
    try {
      const rep = await appelApi(
        `/api/admin/signalements/${signalement.value.id}/${chemin}`,
        { signal: courant.signal },
      );
      const donnees = rep.ok ? await lireJson(rep) : null;
      if (courant.signal.aborted) return;
      if (donnees) recevoir(donnees, signalement.value);
      else echec.value = true;
    } catch (e) {
      if (e.name === "AbortError") return;
      echec.value = true;
    }
    chargement.value = false;
  }

  async function decider(suite, message, corps) {
    if (enCours.value) return;
    const cible = signalement.value;
    enCours.value = true;
    const accepte = await envoyer(`${cible.id}/${suite}`, message, corps);
    if (signalement.value !== cible) return;
    enCours.value = false;
    if (accepte) fermer();
  }

  onUnmounted(() => controleur?.abort());

  return {
    dialogRef,
    signalement,
    chargement,
    echec,
    enCours,
    ouvrir,
    fermer,
    charger,
    decider,
  };
}
