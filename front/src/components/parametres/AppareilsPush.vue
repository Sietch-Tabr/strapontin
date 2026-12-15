<template>
  <div class="param-bloc">
    <h3 class="param-libelle">Appareils avec notifications push</h3>
    <ul class="liste-appareils">
      <li
        v-for="abonnement in abonnements"
        :key="abonnement.endpoint"
        class="ligne-appareil"
      >
        <span class="appareil-info">
          <span>
            {{ abonnement.appareil || "Appareil inconnu" }}
            <span
              v-if="abonnement.endpoint === endpointNavigateur"
              class="badge badge-nouveau"
              >Cet appareil</span
            >
            <span
              v-if="abonnement.enEchecDepuis"
              class="badge badge-avertissement"
              >Envois refusés</span
            >
          </span>
          <span class="param-aide"
            >Abonné depuis le {{ formaterDateHeure(abonnement.creeLe) }}</span
          >
          <span v-if="abonnement.enEchecDepuis" class="param-aide">
            Dernier envoi refusé le
            {{ formaterDateHeure(abonnement.enEchecDepuis) }} :
            {{ abonnement.cause }}.
          </span>
        </span>
        <button
          type="button"
          class="bouton bouton-danger bouton-petit"
          @click="emit('revoquer', abonnement)"
        >
          Révoquer
        </button>
      </li>
      <li v-if="abonnements.length === 0" class="param-aide">
        Aucun appareil abonné aux notifications push.
      </li>
    </ul>
    <div class="param-actions appareils-actions">
      <button
        v-if="afficherActivation"
        type="button"
        class="bouton bouton-secondaire"
        :disabled="pushEnCours"
        @click="emit('activer')"
      >
        Activer sur cet appareil
      </button>
      <button
        v-if="pushAbonne"
        type="button"
        class="bouton bouton-secondaire"
        :disabled="testEnCours"
        @click="emit('tester')"
      >
        Envoyer une notification de test
      </button>
    </div>
  </div>
</template>

<script setup>
import { computed } from "vue";
defineOptions({ name: "AppareilsPush" });

// Liste des appareils abonnés au push et actions de l'appareil courant : l'état et les appels
// restent dans ParametresNotifications, qui les croise avec le formulaire.
const props = defineProps({
  abonnements: { type: Array, required: true },
  endpointNavigateur: { type: String, default: null },
  pushAbonne: { type: Boolean, default: false },
  pushNonEnregistre: { type: Boolean, default: false },
  pushPermission: { type: String, default: "default" },
  pushEnCours: { type: Boolean, default: false },
  testEnCours: { type: Boolean, default: false },
});
const emit = defineEmits(["revoquer", "activer", "tester"]);

const afficherActivation = computed(
  () =>
    props.pushNonEnregistre ||
    (!props.pushAbonne && props.pushPermission !== "denied"),
);

function formaterDateHeure(iso) {
  return new Date(iso).toLocaleString("fr-FR", {
    dateStyle: "short",
    timeStyle: "short",
  });
}
</script>

<style scoped>
.liste-appareils {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: var(--espace-4);
}

.ligne-appareil {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--espace-8);
  padding: var(--espace-4) 0;
  border-bottom: 1px solid var(--border);
}

.ligne-appareil:last-child {
  border-bottom: none;
}

.appareil-info {
  display: flex;
  flex-direction: column;
  gap: var(--espace-1);
  font-size: var(--texte-m);
}

.appareils-actions {
  margin-top: var(--espace-8);
  padding-top: var(--espace-8);
  border-top: var(--trait-fin) solid var(--border);
}
</style>
