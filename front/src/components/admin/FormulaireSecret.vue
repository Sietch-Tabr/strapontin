<template>
  <form class="form-inline" @submit.prevent="emit('sauvegarder', cle, $event)">
    <input
      type="password"
      name="valeur"
      autocomplete="new-password"
      placeholder="Nouvelle valeur…"
      :aria-label="'Valeur de ' + cle"
    />
    <button type="submit" class="bouton bouton-primaire">Enregistrer</button>
  </form>
</template>

<script setup>
defineOptions({ name: "FormulaireSecret" });

// Saisie d'une valeur secrète de configuration : jamais préremplie, le parent lit le champ
// `valeur` de l'événement de soumission.
defineProps({
  cle: { type: String, required: true },
});
const emit = defineEmits(["sauvegarder"]);
</script>
