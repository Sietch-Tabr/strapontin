<template>
  <li class="signalement cadre cadre-serre">
    <div class="signalement-entete">
      <strong class="signalement-titre">{{ type.libelle }}</strong>
      <span class="signalement-entite">{{
        libelleEntite(signalement.entite)
      }}</span>
      <span v-if="signalement.detecteLe" class="texte-note">
        {{ formaterInstant(signalement.detecteLe) }}
      </span>
    </div>
    <p v-if="signalement.decision" class="signalement-decision">
      {{ signalement.decision.motif }}
      <span class="texte-note"
        >({{
          signalement.decision.resolution === "corrigee"
            ? "corrigée"
            : "écartée"
        }}
        le {{ formaterInstant(signalement.decision.priseLe) }})</span
      >
    </p>
    <p v-else class="signalement-explication texte-note">
      {{ type.explication }}
      <template v-if="type.fermeture">
        Rien à faire : l'anomalie {{ type.fermeture }}.
      </template>
    </p>
    <dl
      v-if="!signalement.decision && (signalement.autreSalle || details.length)"
      class="signalement-details texte-note"
    >
      <template v-if="signalement.autreSalle">
        <dt>autre salle</dt>
        <dd>{{ signalement.autreSalle.nom }}</dd>
      </template>
      <template v-for="(d, i) in details" :key="i">
        <dt v-if="d.cle">{{ d.cle }}</dt>
        <dd>
          <a
            v-if="d.lien"
            :href="d.lien"
            target="_blank"
            rel="noopener noreferrer"
            >{{ d.valeur }}</a
          >
          <template v-else>{{ d.valeur }}</template>
        </dd>
      </template>
    </dl>
    <p v-if="conseil" class="alerte alerte-info signalement-conseil">
      <span>{{ signalement.recommandation.preuve }}</span>
      <button
        type="button"
        class="bouton bouton-primaire bouton-petit"
        :aria-label="
          conseil.libelle + ' : ' + libelleEntite(signalement.entite)
        "
        @click="emit('agir', conseil.action, conseil.valeur)"
      >
        {{ conseil.libelle }}
      </button>
    </p>
    <div class="source-actions">
      <button
        v-for="a in actions"
        :key="a.code + (a.valeur ?? '')"
        type="button"
        class="bouton bouton-secondaire bouton-petit"
        :aria-label="a.libelle + ' : ' + libelleEntite(signalement.entite)"
        @click="emit('agir', a.code, a.valeur)"
      >
        {{ a.libelle }}
      </button>
    </div>
  </li>
</template>

<script setup>
defineOptions({ name: "CarteSignalement" });

import { computed } from "vue";
import { formaterInstant } from "../../composables/useDates.js";
import {
  actionsSignalement,
  conseilSignalement,
  decrireType,
  formaterDetails,
  libelleEntite,
} from "../../utils/signalements.js";

const props = defineProps({
  signalement: { type: Object, required: true },
  catalogue: { type: Array, required: true },
});
const emit = defineEmits(["agir"]);

const type = computed(() =>
  decrireType(props.catalogue, props.signalement.type),
);
const details = computed(() => formaterDetails(props.signalement.details));
const actions = computed(() =>
  actionsSignalement(props.signalement, type.value),
);
const conseil = computed(() =>
  conseilSignalement(props.signalement.recommandation),
);
</script>

<style scoped>
.signalement {
  min-width: 0;
}

.signalement-entete {
  display: flex;
  flex-wrap: wrap;
  gap: var(--espace-2) var(--espace-6);
  align-items: baseline;
}

.signalement-entite {
  overflow-wrap: anywhere;
}

.signalement-explication,
.signalement-decision {
  margin: var(--espace-2) 0;
  overflow-wrap: anywhere;
}

.signalement-conseil {
  display: flex;
  flex-wrap: wrap;
  gap: var(--espace-4);
  align-items: center;
  justify-content: space-between;
}

.signalement-details {
  display: grid;
  grid-template-columns: auto 1fr;
  gap: var(--espace-1) var(--espace-6);
  margin: var(--espace-2) 0 var(--espace-4);
  overflow-wrap: anywhere;
}

.signalement-details dd {
  margin: 0;
}
</style>
