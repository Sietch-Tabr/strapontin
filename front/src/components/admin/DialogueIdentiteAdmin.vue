<template>
  <dialog
    id="dialog-identite-admin"
    ref="dialogRef"
    aria-labelledby="titre-identite-admin"
    aria-modal="true"
    @close="abandonner"
  >
    <div class="dialog-entete">
      <h2 id="titre-identite-admin" class="dialog-titre">
        Confirmez votre identité
      </h2>
    </div>
    <form @submit.prevent="valider">
      <div class="form-champ">
        <label class="form-label" for="identite-admin-mot-de-passe"
          >Votre mot de passe</label
        >
        <input
          id="identite-admin-mot-de-passe"
          v-model="motDePasse"
          type="password"
          class="form-control"
          maxlength="200"
          autocomplete="current-password"
          required
        />
      </div>
      <div v-if="totpActif" class="form-champ">
        <label class="form-label" for="identite-admin-code"
          >Code de l'application d'authentification</label
        >
        <input
          id="identite-admin-code"
          v-model="codeTotp"
          type="text"
          class="form-control"
          inputmode="numeric"
          maxlength="20"
          autocomplete="one-time-code"
          required
        />
      </div>
      <div class="dialog-pied">
        <button
          id="dialog-identite-admin-confirmer"
          type="submit"
          class="bouton bouton-primaire"
        >
          Confirmer
        </button>
        <button type="button" class="bouton bouton-texte" @click="fermer">
          Annuler
        </button>
      </div>
    </form>
  </dialog>
</template>

<script setup>
defineOptions({ name: "DialogueIdentiteAdmin" });

import { ref } from "vue";
import { useDialog } from "../../composables/useDialog.js";

defineProps({
  /** Le code n'est demandé que si la double authentification est active. */
  totpActif: { type: Boolean, default: false },
});

const { dialogRef, ouvrir, fermer } = useDialog();
const motDePasse = ref("");
const codeTotp = ref("");
let repondre = null;

/** Rend la saisie de l'administrateur, ou null s'il abandonne. */
function demander() {
  ouvrir();
  return new Promise((resolve) => {
    repondre = resolve;
  });
}

function valider() {
  repondre?.({ motDePasse: motDePasse.value, codeTotp: codeTotp.value });
  repondre = null;
  fermer();
}

// La saisie ne reste jamais en mémoire une fois le dialogue fermé.
function abandonner() {
  repondre?.(null);
  repondre = null;
  motDePasse.value = "";
  codeTotp.value = "";
}

defineExpose({ demander });
</script>
