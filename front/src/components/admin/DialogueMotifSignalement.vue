<template>
  <dialog
    ref="dialogRef"
    aria-labelledby="titre-motif-signalement"
    aria-modal="true"
  >
    <h2 id="titre-motif-signalement" class="dialog-titre">
      Écarter cette anomalie ?
    </h2>
    <form @submit.prevent="valider">
      <p class="dialog-corps">
        {{ intitule }} ne sera plus signalé, sans que la donnée soit corrigée.
      </p>
      <div class="form-champ">
        <label class="form-label" for="champ-motif-signalement">Motif</label>
        <input
          id="champ-motif-signalement"
          v-model="motif"
          type="text"
          class="form-control"
          maxlength="300"
          autocomplete="off"
          required
        />
      </div>
      <div class="dialog-pied">
        <button
          type="submit"
          class="bouton bouton-primaire"
          :disabled="enCours || !motif.trim()"
        >
          Écarter
        </button>
        <button type="button" class="bouton bouton-texte" @click="fermer">
          Annuler
        </button>
      </div>
    </form>
  </dialog>
</template>

<script setup>
defineOptions({ name: "DialogueMotifSignalement" });

import { computed, ref } from "vue";
import { useDialogueSignalement } from "../../composables/useDialogueSignalement.js";
import { libelleEntite } from "../../utils/signalements.js";

const props = defineProps({
  /// Envoie la décision ; vaut `true` si le serveur l'a acceptée.
  envoyer: { type: Function, required: true },
});

const { dialogRef, signalement, enCours, ouvrir, fermer, decider } =
  useDialogueSignalement(props.envoyer);

const motif = ref("");
const intitule = computed(() => libelleEntite(signalement.value?.entite));

function valider() {
  return decider("ecarter", "Anomalie écartée.", { motif: motif.value.trim() });
}

defineExpose({
  /// @param cible signalement à écarter
  ouvrir(cible) {
    motif.value = "";
    ouvrir(cible);
  },
});
</script>
