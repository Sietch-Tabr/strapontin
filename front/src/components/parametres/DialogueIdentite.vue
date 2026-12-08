<template>
  <dialog
    ref="dialogRef"
    aria-labelledby="titre-dialogue-identite"
    aria-modal="true"
    @close="effacer"
  >
    <div class="dialog-entete">
      <h2 id="titre-dialogue-identite" class="dialog-titre">{{ titre }}</h2>
    </div>
    <form @submit.prevent="envoyer">
      <p class="param-aide">{{ explication }}</p>
      <div class="form-champ">
        <label class="form-label" for="identite-mot-de-passe"
          >Mot de passe actuel</label
        >
        <input
          id="identite-mot-de-passe"
          v-model="motDePasse"
          type="password"
          class="form-control"
          maxlength="200"
          autocomplete="current-password"
          required
        />
      </div>
      <div class="form-champ">
        <label class="form-label" for="identite-code"
          >Code de l'application d'authentification</label
        >
        <p id="identite-code-aide" class="form-aide">
          Seulement si la double authentification est activée.
        </p>
        <input
          id="identite-code"
          v-model="codeTotp"
          type="text"
          class="form-control"
          inputmode="numeric"
          maxlength="20"
          autocomplete="one-time-code"
          aria-describedby="identite-code-aide"
        />
      </div>
      <p v-if="erreur" class="alerte alerte-erreur" role="alert">
        {{ erreur }}
      </p>
      <div class="dialog-pied">
        <button
          v-if="danger"
          type="submit"
          class="bouton bouton-danger"
          :disabled="enCours"
        >
          {{ libelleAction }}
        </button>
        <button
          v-else
          type="submit"
          class="bouton bouton-primaire"
          :disabled="enCours"
        >
          {{ libelleAction }}
        </button>
        <button type="button" class="bouton bouton-texte" @click="fermer">
          Annuler
        </button>
      </div>
    </form>
  </dialog>
</template>

<script setup>
defineOptions({ name: "DialogueIdentite" });

import { ref } from "vue";
import { useDialog } from "../../composables/useDialog.js";

const props = defineProps({
  titre: { type: String, required: true },
  explication: { type: String, required: true },
  libelleAction: { type: String, required: true },
  danger: { type: Boolean, default: false },
  /** Envoie la demande ; rend le message d'erreur, ou une chaîne vide si elle a abouti. */
  action: { type: Function, required: true },
});

const { dialogRef, ouvrir, fermer } = useDialog();
const motDePasse = ref("");
const codeTotp = ref("");
const erreur = ref("");
const enCours = ref(false);

// Les secrets ne restent jamais en mémoire du composant une fois le dialogue fermé.
function effacer() {
  motDePasse.value = "";
  codeTotp.value = "";
  erreur.value = "";
}

async function envoyer() {
  if (enCours.value) return;
  enCours.value = true;
  erreur.value = "";
  try {
    erreur.value = await props.action(motDePasse.value, codeTotp.value.trim());
    if (!erreur.value) fermer();
  } finally {
    enCours.value = false;
  }
}

defineExpose({ ouvrir, fermer });
</script>
