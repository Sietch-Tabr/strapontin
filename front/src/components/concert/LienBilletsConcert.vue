<template>
  <a
    v-if="urlSure"
    :href="urlSure"
    target="_blank"
    rel="noopener noreferrer"
    class="bouton bouton-secondaire bouton-petit"
    aria-label="Acheter des billets (ouvre dans un nouvel onglet)"
  >
    <svg class="icone" aria-hidden="true">
      <use href="/icons/lucide-sprite.svg#icon-ticket" />
    </svg>
  </a>
</template>

<script setup>
import { computed } from "vue";
import { urlHttp } from "../../utils/liens.js";
defineOptions({ name: "LienBilletsConcert" });

// Lien vers la billetterie d'un concert, commun aux listes Découverte et Spectacles.
const props = defineProps({
  url: { type: String, default: "" },
});

// Seule une adresse http ou https devient un lien.
const urlSure = computed(() => urlHttp(props.url));
</script>
