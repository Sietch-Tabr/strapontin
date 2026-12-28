<template>
  <dialog
    ref="dialogRef"
    aria-labelledby="titre-localisation-salle"
    aria-modal="true"
  >
    <h2 id="titre-localisation-salle" class="dialog-titre">
      Situer « {{ nom }} »
    </h2>
    <EtatChargement v-if="chargement" />
    <EchecChargement
      v-else-if="echec"
      message="Impossible de chercher cette salle."
      @reessayer="charger"
    />
    <form v-else @submit.prevent="valider">
      <fieldset v-if="propositions.length" class="propositions">
        <legend class="form-label">Adresses trouvées sur OpenStreetMap</legend>
        <button
          v-for="(p, i) in propositions"
          :key="i"
          type="button"
          class="bouton bouton-secondaire bouton-petit"
          @click="retenir(p)"
        >
          {{ [p.nom, p.ville, p.dept].filter(Boolean).join(", ") }}
        </button>
      </fieldset>
      <p v-else class="param-aide">
        Aucune adresse trouvée : saisir la position ou la commune.
      </p>
      <div v-for="c in CHAMPS" :key="c.cle" class="form-champ">
        <label class="form-label" :for="'champ-situation-' + c.cle">{{
          c.libelle
        }}</label>
        <input
          :id="'champ-situation-' + c.cle"
          v-model="champs[c.cle]"
          type="text"
          class="form-control"
          :inputmode="c.saisie"
          :maxlength="c.longueur"
          autocomplete="off"
        />
      </div>
      <p v-if="lienCarte" class="param-aide">
        <a :href="lienCarte" target="_blank" rel="noopener noreferrer"
          >Voir cette position sur la carte</a
        >
      </p>
      <p class="param-aide" role="status">
        {{
          positionIncomplete
            ? "Position incomplète : donner la latitude et la longitude, en degrés."
            : ""
        }}
      </p>
      <div class="dialog-pied">
        <button
          type="submit"
          class="bouton bouton-primaire"
          :disabled="enCours || !demande"
        >
          Enregistrer
        </button>
        <button type="button" class="bouton bouton-texte" @click="fermer">
          Annuler
        </button>
      </div>
    </form>
    <div v-if="chargement || echec" class="dialog-pied">
      <button type="button" class="bouton bouton-texte" @click="fermer">
        Annuler
      </button>
    </div>
  </dialog>
</template>

<script setup>
defineOptions({ name: "DialogueLocalisationSalle" });

import { computed, reactive, shallowRef } from "vue";
import EchecChargement from "../EchecChargement.vue";
import EtatChargement from "../EtatChargement.vue";
import { useDialogueSignalement } from "../../composables/useDialogueSignalement.js";
import { lirePosition, situationModifiee } from "../../utils/signalements.js";

const CHAMPS = [
  { cle: "latitude", libelle: "Latitude", saisie: "text", longueur: 20 },
  { cle: "longitude", libelle: "Longitude", saisie: "text", longueur: 20 },
  { cle: "ville", libelle: "Commune", saisie: "text", longueur: 100 },
  { cle: "dept", libelle: "Département", saisie: "text", longueur: 3 },
];

const props = defineProps({
  /// Envoie la décision ; vaut `true` si le serveur l'a acceptée.
  envoyer: { type: Function, required: true },
});

const champs = reactive({ latitude: "", longitude: "", ville: "", dept: "" });
const actuelle = shallowRef({});
const propositions = shallowRef([]);

const {
  dialogRef,
  signalement,
  chargement,
  echec,
  enCours,
  ouvrir,
  fermer,
  charger,
  decider,
} = useDialogueSignalement(props.envoyer, "localisation", (data) => {
  actuelle.value = data.actuelle;
  propositions.value = data.propositions;
  retenir(data.actuelle);
});

const nom = computed(() => signalement.value?.entite.nom);
const position = computed(() => lirePosition(champs));
const positionIncomplete = computed(() => position.value === null);
const demande = computed(() => situationModifiee(actuelle.value, champs));
const lienCarte = computed(() => {
  const { latitude, longitude } = position.value ?? {};
  return latitude === undefined
    ? null
    : `https://www.openstreetmap.org/?mlat=${latitude}&mlon=${longitude}#map=17/${latitude}/${longitude}`;
});

// Une valeur absente de l'adresse retenue revient à celle enregistrée, jamais à la précédente.
function retenir(situation) {
  for (const { cle } of CHAMPS) {
    champs[cle] = String(situation[cle] ?? actuelle.value[cle] ?? "");
  }
}

function valider() {
  if (!demande.value) return;
  return decider(
    "localisation",
    "Situation de la salle enregistrée.",
    demande.value,
  );
}

defineExpose({ ouvrir });
</script>

<style scoped>
.propositions {
  display: grid;
  gap: var(--espace-4);
  justify-items: start;
  margin: 0 0 var(--espace-6);
  padding: 0;
  border: 0;
}
</style>
