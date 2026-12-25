<template>
  <div class="etat-vide" role="alert">
    <p class="etat-vide-titre">{{ message }}</p>
    <p class="etat-vide-texte">Vérifiez votre connexion et réessayez.</p>
    <button
      type="button"
      class="bouton bouton-secondaire"
      @click="$emit('reessayer')"
    >
      Réessayer
    </button>
  </div>
</template>

<script setup>
defineProps({
  message: { type: String, required: true },
});
defineEmits(["reessayer"]);
</script>
