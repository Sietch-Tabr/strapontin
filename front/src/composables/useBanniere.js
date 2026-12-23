import { appelApi } from "../utils/api.js";
import { ref, onMounted, onUnmounted } from "vue";
import { useRouter } from "vue-router";
import { parseJsonOuNull } from "../utils/reponseJson.js";
import { estNavigationReelle } from "../utils/navigationReelle.js";

const banniere = ref(null);
const visible = ref(false);
let minuterie = null;
// Survol et focus clavier suspendent la fermeture : le temps restant reprend ensuite.
const suspensions = new Set();
let reste = 0;
let departMinuterie = 0;
let idMinutee = null;
/**
 * id de la bannière dont la minuterie (10 s info / 20 s warning) a déjà expiré.
 * Drapeau en mémoire (pas sessionStorage) : un rechargement complet ré-affiche une fois.
 * seul le poll périodique (chargerBanniere) respecte ce drapeau — une navigation SPA
 * (afficherSiPertinente) doit réafficher la bannière malgré l'auto-masquage, conformément à
 * Design-et-navigation.md ("réapparaît à chaque changement de page, sauf fermeture manuelle").
 */
let idAutoMasque = null;
// un seul interval de polling au niveau module, partagé entre toutes les instances.
let intervalPoll = null;
let nbInstances = 0;

const DELAIS = { info: 10000, warning: 20000 };

function estDismissed(id) {
  return !!id && sessionStorage.getItem("banniere_dismissed_id") === id;
}

function estAutoMasque(id) {
  return !!id && idAutoMasque === id;
}

function armerMinuterie() {
  departMinuterie = Date.now();
  minuterie = setTimeout(() => {
    visible.value = false;
    idAutoMasque = banniere.value?.id;
    minuterie = null;
    reste = 0;
  }, reste);
}

function arreterMinuterie() {
  if (minuterie) clearTimeout(minuterie);
  minuterie = null;
}

// Relire la même bannière pendant une suspension ne lui rend pas son délai entier.
function lancerMinuterie(val) {
  if (suspensions.size > 0 && val.id === idMinutee) return;
  arreterMinuterie();
  idMinutee = val.id;
  reste = DELAIS[val.type] ?? 0;
  if (reste && suspensions.size === 0) armerMinuterie();
}

export function suspendreFermeture(motif) {
  if (suspensions.size === 0 && minuterie) {
    reste -= Date.now() - departMinuterie;
    arreterMinuterie();
  }
  suspensions.add(motif);
}

export function reprendreFermeture(motif) {
  if (suspensions.delete(motif) && suspensions.size === 0 && reste > 0) {
    armerMinuterie();
  }
}

// Un élément retiré sous le curseur n'émet aucune sortie de survol.
function oublierSuspensions() {
  suspensions.clear();
  reste = 0;
  arreterMinuterie();
}

// Récupère l'état courant de la bannière côté serveur et met à jour le cache partagé.
// Échec réseau : ignoré (best-effort), on garde l'état affiché tel quel.
async function fetcherBanniere() {
  try {
    const rep = await appelApi("/api/banniere/json", { arrierePlan: true });
    const texte = rep.ok ? await rep.text() : "";
    const data = parseJsonOuNull(texte);
    banniere.value = data;
    return { ok: true, data };
  } catch (_) {
    return { ok: false, data: null };
  }
}

function appliquerVisibilite(data, respecterAutoMasque) {
  if (
    !data?.message ||
    estDismissed(data.id) ||
    (respecterAutoMasque && estAutoMasque(data.id))
  ) {
    visible.value = false;
    oublierSuspensions();
    return;
  }
  visible.value = true;
  lancerMinuterie(data);
}

/**
 * Affiche la bannière si elle existe et n'a pas été rejetée manuellement.
 *
 * Revalide toujours contre le serveur (pas seulement le cache module-scope) : une bannière
 * effacée côté admin doit cesser de réapparaître immédiatement, même chez un utilisateur qui ne
 * l'a jamais fermée manuellement (pas de flag sessionStorage posé dans ce cas).
 *
 * contrairement à chargerBanniere (poll périodique — ne doit pas ressusciter une
 * bannière auto-masquée sans navigation réelle), une navigation SPA doit réafficher une bannière
 * auto-masquée (types info/warning, Design-et-navigation.md) — seule une fermeture manuelle doit
 * bloquer la réapparition, via estDismissed (sessionStorage, persistant).
 */
export async function afficherSiPertinente() {
  const { ok, data } = await fetcherBanniere();
  if (!ok) return;
  appliquerVisibilite(data, false);
}

export async function chargerBanniere() {
  const { ok, data } = await fetcherBanniere();
  if (!ok) return;
  appliquerVisibilite(data, true);
}

// Exposé pour les tests uniquement (état module-scope non accessible sans montage Vue Router).
export function _etatBanniereTest() {
  return { banniere, visible };
}

export function useBanniere() {
  const router = useRouter();

  // Relue à chaque changement de page, pas à la résolution de la route initiale : App.vue la
  // charge déjà au montage.
  const retirerGarde = router.afterEach((vers, depuis, echec) => {
    if (!echec && estNavigationReelle(vers, depuis)) afficherSiPertinente();
  });

  onMounted(() => {
    nbInstances += 1;
    if (!intervalPoll) {
      intervalPoll = setInterval(chargerBanniere, 60000);
    }
  });

  onUnmounted(() => {
    retirerGarde();
    nbInstances -= 1;
    if (nbInstances <= 0 && intervalPoll) {
      clearInterval(intervalPoll);
      intervalPoll = null;
    }
  });

  return {
    banniere,
    visible,
    fermer() {
      if (banniere.value?.id) {
        sessionStorage.setItem("banniere_dismissed_id", banniere.value.id);
      }
      visible.value = false;
      oublierSuspensions();
    },
  };
}
