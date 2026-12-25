<template>
  <div v-if="erreur" class="alerte alerte-erreur" role="alert">
    {{ erreur }}
  </div>
  <p v-if="enRecherche" class="texte-note" role="status">Recherche en cours…</p>
  <EtatChargement v-if="chargement" />
  <EchecChargement
    v-else-if="echec"
    :message="message"
    @reessayer="$emit('reessayer')"
  />
</template>

<script setup>
import EchecChargement from "./EchecChargement.vue";
import EtatChargement from "./EtatChargement.vue";

defineProps({
  chargement: { type: Boolean, required: true },
  echec: { type: Boolean, required: true },
  enRecherche: { type: Boolean, default: false },
  erreur: { type: String, default: "" },
  message: { type: String, required: true },
});
defineEmits(["reessayer"]);
</script>
