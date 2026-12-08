<template>
  <span v-if="statut === 'cancelled'" class="badge badge-annule">Annulé</span>
  <span
    v-if="statut === 'rescheduled' || statut === 'postponed'"
    class="badge badge-reporte"
    >Reporté</span
  >
  <span v-if="statut === 'offsale'" class="badge badge-complet">Complet</span>
  <BadgeDateAConfirmer v-if="dateAConfirmer" />
</template>

<script setup>
import BadgeDateAConfirmer from "./BadgeDateAConfirmer.vue";

defineOptions({ name: "BadgesStatutConcert" });

// Badges d'un concert annulé, reporté, complet ou de date à confirmer, communs aux listes
// Découverte et Spectacles.
defineProps({
  statut: { type: String, default: "" },
  dateAConfirmer: { type: Boolean, default: false },
});
</script>
