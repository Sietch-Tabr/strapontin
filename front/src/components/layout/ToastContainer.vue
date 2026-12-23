<template>
  <!-- Une modale rend inerte tout ce qui est hors d'elle : les messages la suivent. -->
  <Teleport :to="cible">
    <div class="toast-conteneur">
      <div
        v-for="toast in toasts"
        :key="toast.id"
        class="alerte"
        :class="'alerte-' + toast.type"
        :role="toast.type === 'erreur' ? 'alert' : 'status'"
        :style="{ '--indice-toast': toast.indice }"
      >
        {{ toast.message }}
        <button
          type="button"
          class="bouton-icone toast-fermer"
          aria-label="Fermer"
          @click="fermerToast(toast.id)"
        >
          <svg class="icone" aria-hidden="true">
            <use href="/icons/lucide-sprite.svg#icon-x" />
          </svg>
        </button>
      </div>
    </div>
  </Teleport>
</template>

<script setup>
defineOptions({ name: "ToastContainer" });

import { nextTick, onMounted, onUnmounted, shallowRef, watch } from "vue";
import { useRoute } from "vue-router";
import { useToasts } from "../../composables/useToasts.js";

const { toasts, fermerToast } = useToasts();
const cible = shallowRef("body");

function suivreModale() {
  cible.value = [...document.querySelectorAll("dialog:modal")].at(-1) ?? "body";
}

watch(() => toasts.value.length, suivreModale);
const apresFermeture = () => nextTick(suivreModale);
// Une modale démontée par une navigation n'émet pas "close".
const route = useRoute();
watch(() => route.path, apresFermeture);
onMounted(() => document.addEventListener("close", apresFermeture, true));
onUnmounted(() => document.removeEventListener("close", apresFermeture, true));
</script>

<style scoped>
.toast-fermer {
  position: absolute;
  top: 0.5rem;
  right: 0.5rem;
}
</style>
