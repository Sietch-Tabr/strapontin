<template>
  <span class="badge badge-a-verifier" :title="explication"
    >Date à confirmer<span class="lecteur-ecran"> : {{ explication }}</span></span
  >
</template>

<script setup>
defineOptions({ name: "BadgeDateAConfirmer" });

// Concert d'un pass de plusieurs jours : l'explication est lue par les lecteurs d'écran,
// l'infobulle seule n'étant atteinte ni au clavier ni au toucher.
const explication =
  "pass de plusieurs jours, l'artiste joue l'un des jours et la date affichée est celle du premier.";
</script>
