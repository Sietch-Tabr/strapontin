<template>
  <AuthLayout>
    <h1 class="auth-titre">{{ titre }}</h1>
    <p class="auth-sous-titre">{{ sousTitre }}</p>

    <div
      v-if="erreur"
      role="alert"
      aria-live="assertive"
      class="alerte alerte-erreur"
    >
      {{ erreur }}
    </div>

    <div v-if="succes" role="status" class="alerte alerte-succes">
      {{ messageSucces }}
    </div>

    <form v-if="!succes" @submit.prevent="soumettre">
      <div class="form-groupe">
        <label for="email">Adresse email</label>
        <input
          id="email"
          ref="champEmail"
          v-model="email"
          name="email"
          type="email"
          autocomplete="email"
          required
        />
      </div>
      <button
        type="submit"
        class="bouton bouton-primaire bouton-pleine-largeur"
        :disabled="chargement"
      >
        {{ libelleBouton }}
      </button>
    </form>

    <p class="auth-lien-secondaire">
      <RouterLink to="/login">← Retour à la connexion</RouterLink>
    </p>
  </AuthLayout>
</template>

<script setup>
import { appelApi, lireJson } from "../../utils/api.js";
defineOptions({ name: "DemandeParEmail" });

import { ref, onMounted } from "vue";
import AuthLayout from "./AuthLayout.vue";

const props = defineProps({
  titre: { type: String, required: true },
  sousTitre: { type: String, required: true },
  libelleBouton: { type: String, required: true },
  messageSucces: { type: String, required: true },
  url: { type: String, required: true },
});

const email = ref("");
const chargement = ref(false);
const succes = ref(false);
const erreur = ref("");
const champEmail = ref(null);

onMounted(() => {
  champEmail.value?.focus();
});

async function soumettre() {
  erreur.value = "";
  chargement.value = true;
  try {
    // Le serveur répond 200 adresse connue ou non (anti-énumération) : seuls un échec de la
    // requête (hors ligne, délai) ou un refus (429, 5xx) se distinguent du succès.
    const reponse = await appelApi(props.url, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ email: email.value }),
    });
    if (reponse.ok) {
      succes.value = true;
    } else {
      const corps = reponse.status === 503 ? await lireJson(reponse) : {};
      erreur.value =
        reponse.status === 429
          ? "Trop de demandes. Patientez quelques minutes avant de réessayer."
          : corps.erreur ||
            "Impossible de continuer. Réessayez dans un instant.";
    }
  } catch (_) {
    erreur.value =
      "Impossible de continuer. Vérifiez votre connexion et réessayez.";
  } finally {
    chargement.value = false;
  }
}
</script>
