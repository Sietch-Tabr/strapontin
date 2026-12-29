<template>
  <dialog
    ref="dialogRef"
    class="dialogue-fiches"
    aria-labelledby="titre-fiches-signalement"
    aria-modal="true"
  >
    <h2 id="titre-fiches-signalement" class="dialog-titre">
      Fiches concernées
    </h2>
    <EtatChargement v-if="chargement" />
    <EchecChargement
      v-else-if="echec"
      message="Impossible de charger les fiches."
      @reessayer="charger"
    />
    <p v-else-if="!fiches.length" class="etat-vide-texte">
      Ces fiches n'existent plus.
    </p>
    <ul v-else class="liste-fiches">
      <li v-for="f in fiches" :key="f.id" class="cadre cadre-serre fiche">
        <label class="fiche-choix">
          <input
            v-model="choisies"
            type="checkbox"
            :value="f.id"
            :aria-describedby="'seance-' + f.id + ' lecture-' + f.id"
          />
          <strong>{{ f.artiste || "Sans intitulé" }}</strong>
        </label>
        <p :id="'seance-' + f.id" class="fiche-ligne">
          {{ formaterSeance(f) }}
        </p>
        <p :id="'lecture-' + f.id" class="fiche-ligne texte-note">
          <span
            class="badge"
            :class="f.nonRenvoyee ? 'badge-avertissement' : 'badge-succes'"
            >{{ f.nonRenvoyee ? "Plus renvoyée" : "Renvoyée" }}</span
          >
          {{ formaterLecture(f) }}
        </p>
        <p v-if="f.liens.length" class="fiche-ligne">
          <a
            v-for="l in f.liens"
            :key="l.url"
            :href="l.url"
            target="_blank"
            rel="noopener noreferrer"
            class="fiche-lien"
            >{{ l.source }}</a
          >
        </p>
      </li>
    </ul>
    <div class="dialog-pied fiches-actions">
      <button
        type="button"
        class="bouton bouton-secondaire"
        :disabled="enCours || !choisies.length"
        @click="appliquer('ECARTER')"
      >
        Masquer
      </button>
      <button
        type="button"
        class="bouton bouton-secondaire"
        :disabled="enCours || !choisies.length"
        @click="appliquer('ANNULER')"
      >
        Annoncer annulée
      </button>
      <button
        type="button"
        class="bouton bouton-secondaire"
        :disabled="enCours || !choisies.length"
        @click="appliquer('MAINTENIR')"
      >
        Maintenir
      </button>
      <button type="button" class="bouton bouton-secondaire" @click="fermer">
        Fermer
      </button>
    </div>
    <p class="param-aide">
      « Masquer » retire une fiche en double ou erronée. « Annoncer annulée »
      montre la séance comme annulée. Ces décisions résistent aux collectes et
      s'annulent depuis « Traitées ».
    </p>
  </dialog>
</template>

<script setup>
defineOptions({ name: "DialogueFichesSignalement" });

import { ref, shallowRef } from "vue";
import EchecChargement from "../EchecChargement.vue";
import EtatChargement from "../EtatChargement.vue";
import { useDialogueSignalement } from "../../composables/useDialogueSignalement.js";
import {
  decisionFiches,
  formaterLecture,
  formaterSeance,
} from "../../utils/signalements.js";

const props = defineProps({
  /// Envoie la décision ; vaut `true` si le serveur l'a acceptée.
  envoyer: { type: Function, required: true },
  /// Demande confirmation avant d'annoncer `nombre` séances annulées.
  confirmer: { type: Function, required: true },
});

const fiches = shallowRef([]);
const choisies = ref([]);

const {
  dialogRef,
  chargement,
  echec,
  enCours,
  ouvrir,
  fermer,
  charger,
  decider,
} = useDialogueSignalement(props.envoyer, "fiches", (lues, signalement) => {
  fiches.value = lues;
  choisies.value = [...(signalement.recommandation?.valeurs ?? [])];
});

async function appliquer(decision) {
  const nombre = choisies.value.length;
  if (decision === "ANNULER" && !(await props.confirmer(nombre))) return;
  return decider("fiches", decisionFiches(decision, nombre).fait, {
    decision,
    fiches: choisies.value,
  });
}

defineExpose({
  /// @param cible signalement dont on compare les fiches
  ouvrir(cible) {
    fiches.value = [];
    choisies.value = [];
    ouvrir(cible);
  },
});
</script>

<style scoped>
.dialogue-fiches {
  max-width: 40rem;
}

.fiches-actions {
  flex-wrap: wrap;
}

.liste-fiches {
  list-style: none;
  margin: var(--espace-6) 0;
  padding: 0;
  display: grid;
  gap: var(--espace-4);
}

.fiche {
  min-width: 0;
  overflow-wrap: anywhere;
}

.fiche-choix {
  display: flex;
  gap: var(--espace-4);
  align-items: baseline;
}

.fiche-ligne {
  margin: var(--espace-2) 0 0;
}

.fiche-lien {
  margin-right: var(--espace-6);
}
</style>
