<template>
  <span v-if="presente" class="badge badge-succes">{{ libelle }}</span>
  <span v-else class="badge badge-manquant" role="status">{{
    libelleAbsente
  }}</span>
</template>

<script setup>
defineOptions({ name: "BadgeConfiguration" });

// Présence d'une clé de configuration, sans jamais en montrer la valeur.
defineProps({
  presente: { type: Boolean, default: false },
  libelle: { type: String, default: "Configurée" },
  libelleAbsente: { type: String, default: "Non configurée" },
});
</script>
