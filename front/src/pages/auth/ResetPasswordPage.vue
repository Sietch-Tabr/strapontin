<template>
  <AuthLayout>
    <h1 class="auth-titre">
      {{ estInvite ? "Créer votre compte" : "Nouveau mot de passe" }}
    </h1>
    <p class="auth-sous-titre">
      <template v-if="estInvite">
        Choisissez votre identifiant de connexion et votre mot de passe.
      </template>
      <template v-else>
        Choisissez un mot de passe d'au moins 12 caractères.
      </template>
    </p>

    <div
      v-if="erreur"
      role="alert"
      aria-live="assertive"
      class="alerte alerte-erreur"
    >
      {{ erreur }}
    </div>

    <div v-if="typeIllisible" role="alert" class="alerte alerte-erreur">
      Impossible de lire le lien. Vérifiez votre connexion et réessayez.
      <button type="button" class="bouton bouton-secondaire" @click="lireType">
        Réessayer
      </button>
    </div>

    <form v-if="!chargementType && !typeIllisible" @submit.prevent="soumettre">
      <input type="hidden" name="token" :value="token" />
      <div v-if="estInvite" class="form-groupe">
        <label for="identifiant">Identifiant de connexion</label>
        <input
          id="identifiant"
          ref="champIdentifiant"
          v-model="identifiant"
          name="identifiant"
          type="text"
          required
          :minlength="IDENTIFIANT_MIN"
          :maxlength="IDENTIFIANT_MAX"
          :pattern="IDENTIFIANT_MOTIF"
          autocomplete="username"
          aria-describedby="aide-identifiant"
        />
        <p id="aide-identifiant" class="form-aide">{{ AIDE_IDENTIFIANT }}</p>
      </div>
      <div class="form-groupe">
        <label for="mot-de-passe">Nouveau mot de passe</label>
        <input
          id="mot-de-passe"
          ref="champMotDePasse"
          v-model="motDePasse"
          name="motDePasse"
          type="password"
          autocomplete="new-password"
          :minlength="MOT_DE_PASSE_MIN"
          aria-describedby="aide-mot-de-passe"
          required
        />
        <p id="aide-mot-de-passe" class="form-aide">{{ AIDE_MOT_DE_PASSE }}</p>
      </div>
      <button
        type="submit"
        class="bouton bouton-primaire bouton-pleine-largeur"
        :disabled="chargement"
      >
        {{ estInvite ? "Créer mon compte" : "Enregistrer" }}
      </button>
    </form>

    <p v-if="!estInvite" class="auth-lien-secondaire">
      <RouterLink to="/forgot-password">Renvoyer un lien</RouterLink>
    </p>
  </AuthLayout>
</template>

<script setup>
import { appelApi, lireJson } from "../../utils/api.js";
import {
  AIDE_IDENTIFIANT,
  AIDE_MOT_DE_PASSE,
  IDENTIFIANT_MAX,
  IDENTIFIANT_MIN,
  IDENTIFIANT_MOTIF,
  MOT_DE_PASSE_MIN,
} from "../../utils/identifiant.js";
defineOptions({ name: "ResetPasswordPage" });

import { ref, onMounted, nextTick } from "vue";
import { useRoute, useRouter } from "vue-router";
import AuthLayout from "../../components/auth/AuthLayout.vue";
import { useSession } from "../../composables/useSession.js";

const route = useRoute();
const router = useRouter();
const { chargerSession } = useSession();

const token = route.query.token ?? "";
const identifiant = ref("");
const motDePasse = ref("");
const chargement = ref(false);
const chargementType = ref(true);
const typeIllisible = ref(false);
const erreur = ref("");
const estInvite = ref(false);
const champMotDePasse = ref(null);
const champIdentifiant = ref(null);

onMounted(() => {
  if (!token) {
    router.replace("/forgot-password");
    return;
  }
  lireType();
});

// Sans le type du lien, le formulaire consommerait une invitation sans créer le compte.
async function lireType() {
  chargementType.value = true;
  typeIllisible.value = false;
  try {
    const rep = await appelApi(
      `/api/auth/type-token?token=${encodeURIComponent(token)}`,
    );
    if (rep.ok) {
      const data = await lireJson(rep);
      estInvite.value = data.type === "invite";
    } else {
      typeIllisible.value = true;
    }
  } catch (_) {
    typeIllisible.value = true;
  } finally {
    chargementType.value = false;
  }
  await nextTick();
  if (estInvite.value) {
    champIdentifiant.value?.focus();
  } else {
    champMotDePasse.value?.focus();
  }
}

async function soumettre() {
  erreur.value = "";
  chargement.value = true;
  try {
    const corps = { token, motDePasse: motDePasse.value };
    if (estInvite.value) corps.identifiant = identifiant.value;
    const rep = await appelApi("/api/auth/reset-password", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(corps),
    });
    if (rep.ok) {
      if (estInvite.value) {
        await chargerSession();
        router.push("/");
      } else {
        router.push("/login?reset=true");
      }
      return;
    }
    const data = await lireJson(rep);
    erreur.value =
      data.erreur ??
      "Lien invalide ou expiré. Recommencez depuis le formulaire.";
  } catch (_) {
    erreur.value =
      "Impossible de continuer. Vérifiez votre connexion et réessayez.";
  } finally {
    chargement.value = false;
  }
}
</script>
