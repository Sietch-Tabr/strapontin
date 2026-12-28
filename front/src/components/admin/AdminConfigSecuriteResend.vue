<template>
  <div id="securite-resend" class="param-bloc">
    <h3 class="param-libelle">Sécurité du compte Resend</h3>
    <p class="param-aide">
      Contrôles faits par Resend sur ses clés, ses membres et la version de sa
      bibliothèque.
    </p>
    <EtatChargement v-if="chargement" />
    <EchecChargement v-else-if="echec" :message="echec" @reessayer="charger" />
    <template v-else>
      <ul class="controles">
        <li v-for="c in controles" :key="c.id" class="controle">
          <span class="badge" :class="c.classe">{{ c.statut }}</span>
          <span>{{ c.libelle }}</span>
          <span v-if="c.correction" class="texte-note">{{ c.correction }}</span>
          <a
            v-if="c.correction && c.lien"
            :href="c.lien"
            target="_blank"
            rel="noopener noreferrer"
            :aria-label="'Ouvrir dans Resend : ' + c.libelle"
            >Ouvrir dans Resend</a
          >
          <button
            v-if="c.detaillable"
            type="button"
            class="bouton bouton-secondaire bouton-mini"
            :aria-label="'Détail : ' + c.libelle"
            :aria-expanded="constats[c.id] ? 'true' : 'false'"
            @click="detailler(c)"
          >
            Détail
          </button>
          <span class="texte-note" aria-live="polite">{{
            constats[c.id] &&
            (constats[c.id].join(", ") || "Plus aucun élément en cause.")
          }}</span>
        </li>
      </ul>
      <button
        type="button"
        class="bouton bouton-secondaire bouton-petit"
        :disabled="relance"
        @click="relancer"
      >
        Relancer les contrôles
      </button>
    </template>
  </div>
</template>

<script setup>
defineOptions({ name: "AdminConfigSecuriteResend" });

import { onMounted, onUnmounted, ref, shallowRef } from "vue";
import EchecChargement from "../EchecChargement.vue";
import EtatChargement from "../EtatChargement.vue";
import { useToasts } from "../../composables/useToasts.js";
import { appelApi, lireJson } from "../../utils/api.js";
import { decrireControle } from "../../utils/controlesResend.js";

const URL_CONTROLES = "/api/admin/resend/controles-securite";

const { afficherToast } = useToasts();

const controles = shallowRef([]);
const constats = ref({});
const chargement = ref(true);
const echec = ref("");
const relance = ref(false);
const demontage = new AbortController();

// Corps de la réponse, ou une erreur dont le message est affichable.
async function appeler(chemin, options = {}) {
  let rep;
  try {
    rep = await appelApi(URL_CONTROLES + chemin, {
      ...options,
      signal: demontage.signal,
    });
  } catch (e) {
    if (e.name === "AbortError") throw e;
    throw new Error(
      "Impossible de joindre le serveur. Vérifiez votre connexion et réessayez.",
      { cause: e },
    );
  }
  const data = await lireJson(rep);
  if (!rep.ok) throw new Error(data.erreur || "Resend n'a pas répondu.");
  return data;
}

async function charger() {
  chargement.value = true;
  echec.value = "";
  constats.value = {};
  try {
    const lus = await appeler("");
    controles.value = (Array.isArray(lus) ? lus : []).map((c) => ({
      id: c.id,
      lien: c.lien,
      ...decrireControle(c),
    }));
  } catch (e) {
    if (e.name === "AbortError") return;
    echec.value = e.message;
  }
  chargement.value = false;
}

async function detailler(controle) {
  if (constats.value[controle.id]) {
    delete constats.value[controle.id];
    return;
  }
  try {
    constats.value[controle.id] = await appeler(`/${controle.id}/constats`);
  } catch (e) {
    if (e.name !== "AbortError") afficherToast(e.message, "erreur");
  }
}

async function relancer() {
  relance.value = true;
  try {
    await appeler("/relancer", { method: "POST" });
    afficherToast(
      "Contrôles relancés : résultats d'ici quelques minutes.",
      "succes",
    );
  } catch (e) {
    if (e.name !== "AbortError") afficherToast(e.message, "erreur");
  }
  relance.value = false;
}

onMounted(charger);
onUnmounted(() => demontage.abort());
</script>

<style scoped>
.controles {
  list-style: none;
  margin: 0 0 var(--espace-6);
  padding: 0;
  display: grid;
  gap: var(--espace-4);
}

.controle {
  display: flex;
  flex-wrap: wrap;
  gap: var(--espace-2) var(--espace-4);
  align-items: baseline;
  overflow-wrap: anywhere;
}
</style>
