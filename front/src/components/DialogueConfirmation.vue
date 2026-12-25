<template>
  <dialog
    ref="dialogRef"
    class="dialogue-confirmation"
    :aria-labelledby="idTitre"
    aria-modal="true"
    @close="conclure('annuler')"
  >
    <h2 :id="idTitre" class="dialog-titre">
      {{ contenu.titre }}
    </h2>
    <p class="dialog-corps">{{ contenu.message }}</p>
    <div class="dialog-pied">
      <button
        v-if="contenu.danger"
        type="button"
        class="bouton bouton-danger"
        @click="conclure('action')"
      >
        {{ contenu.action }}
      </button>
      <button
        v-else
        type="button"
        class="bouton bouton-primaire"
        @click="conclure('action')"
      >
        {{ contenu.action }}
      </button>
      <button
        v-if="contenu.secondaire"
        type="button"
        class="bouton bouton-danger"
        @click="conclure('secondaire')"
      >
        {{ contenu.secondaire }}
      </button>
      <button
        ref="boutonAnnuler"
        type="button"
        class="bouton bouton-texte"
        @click="conclure('annuler')"
      >
        {{ contenu.annuler }}
      </button>
    </div>
  </dialog>
</template>

<script setup>
defineOptions({ name: "DialogueConfirmation" });

import { nextTick, ref, shallowRef, useId } from "vue";

// Une page peut en porter plusieurs : un identifiant par instance.
const idTitre = useId();
const dialogRef = ref(null);
const boutonAnnuler = ref(null);
const contenu = shallowRef({
  titre: "",
  message: "",
  action: "",
  secondaire: "",
  annuler: "Annuler",
});
let resoudre = null;

/// Ouvre le dialogue ; la promesse vaut "action", "secondaire" ou "annuler" (fermeture comprise).
function choisir({
  titre,
  message,
  action,
  secondaire = "",
  annuler = "Annuler",
  danger = false,
}) {
  contenu.value = { titre, message, action, secondaire, annuler, danger };
  dialogRef.value?.showModal();
  // Entrée répétée au clavier ne doit pas valider une action destructrice.
  if (danger) nextTick(() => boutonAnnuler.value?.focus());
  return new Promise((resolve) => {
    resoudre = resolve;
  });
}

/// Confirmation simple : la promesse vaut true si l'utilisateur confirme.
async function demander(options) {
  return (await choisir(options)) === "action";
}

function conclure(choix) {
  const r = resoudre;
  resoudre = null;
  if (dialogRef.value?.open) dialogRef.value.close();
  r?.(choix);
}

defineExpose({ demander, choisir });
</script>
