<template>
  <div class="filtres-bascule">
    <button
      :id="idBouton"
      type="button"
      class="bouton bouton-secondaire bouton-petit"
      :aria-expanded="visibles ? 'true' : 'false'"
      :aria-controls="controle"
      @click="visibles = !visibles"
    >
      <svg class="icone" aria-hidden="true">
        <use href="/icons/lucide-sprite.svg#icon-sliders-horizontal" />
      </svg>
      <span>Filtres{{ nombre > 0 ? " · " + nombre : "" }}</span>
    </button>
  </div>
</template>

<script setup>
const visibles = defineModel("visibles", { type: Boolean, required: true });
defineProps({
  nombre: { type: Number, required: true },
  controle: { type: String, required: true },
  idBouton: { type: String, default: undefined },
});
</script>
