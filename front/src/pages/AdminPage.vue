<template>
  <div>
    <div class="page-entete">
      <h1>Administration</h1>
    </div>

    <select
      v-if="estMobile"
      :value="ongletActif"
      class="param-onglets-mobile"
      aria-label="Sections de l'administration"
      @change="naviguerVers($event.target.value)"
    >
      <option
        v-for="onglet in onglets"
        :key="onglet.ancre"
        :value="onglet.ancre"
      >
        {{ onglet.label }}
      </option>
    </select>

    <nav v-else class="param-onglets" aria-label="Sections de l'administration">
      <a
        v-for="onglet in onglets"
        :key="onglet.ancre"
        :href="onglet.ancre"
        class="param-onglet"
        :class="{ actif: ongletActif === onglet.ancre }"
        :aria-current="ongletActif === onglet.ancre ? 'true' : undefined"
        @click.prevent="naviguerVers(onglet.ancre)"
        >{{ onglet.label }}</a
      >
    </nav>

    <div v-if="administrateur" class="admin-sections">
      <KeepAlive><AdminJobs v-if="ongletActif === '#jobs'" /></KeepAlive>
      <KeepAlive><AdminSources v-if="ongletActif === '#sources'" /></KeepAlive>
      <KeepAlive
        ><AdminATraiter v-if="ongletActif === '#a-traiter'"
      /></KeepAlive>
      <KeepAlive
        ><AdminReferentiel v-if="ongletActif === '#referentiel'"
      /></KeepAlive>
      <KeepAlive><AdminLogs v-if="ongletActif === '#logs'" /></KeepAlive>
      <KeepAlive
        ><AdminConfig v-if="ongletActif === '#configuration'"
      /></KeepAlive>
      <KeepAlive
        ><AdminBanniere v-if="ongletActif === '#communication'"
      /></KeepAlive>
      <KeepAlive
        ><AdminUtilisateurs v-if="ongletActif === '#utilisateurs'"
      /></KeepAlive>
      <KeepAlive
        ><AdminMiseAJour v-if="ongletActif === '#mise-a-jour'"
      /></KeepAlive>
    </div>
  </div>
</template>

<script setup>
defineOptions({ name: "AdminPage" });

import { computed, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { useEstMobile } from "../composables/useBreakpoint.js";
import { useSession } from "../composables/useSession.js";
import AdminJobs from "../components/admin/AdminJobs.vue";
import AdminSources from "../components/admin/AdminSources.vue";
import AdminATraiter from "../components/admin/AdminATraiter.vue";
import AdminReferentiel from "../components/admin/AdminReferentiel.vue";
import AdminLogs from "../components/admin/AdminLogs.vue";
import AdminConfig from "../components/admin/AdminConfig.vue";
import AdminBanniere from "../components/admin/AdminBanniere.vue";
import AdminUtilisateurs from "../components/admin/AdminUtilisateurs.vue";
import AdminMiseAJour from "../components/admin/AdminMiseAJour.vue";

const route = useRoute();
const router = useRouter();
const estMobile = useEstMobile();
// Aucun onglet n'est monté (donc aucun appel d'administration) avant de connaître le rôle ;
// la navigation, elle, s'affiche aussitôt.
const { session } = useSession();
const administrateur = computed(() => session.value?.role === "admin");

const onglets = [
  { ancre: "#jobs", label: "Tableau de bord" },
  { ancre: "#a-traiter", label: "À traiter" },
  { ancre: "#referentiel", label: "Référentiel" },
  { ancre: "#sources", label: "Sources" },
  { ancre: "#logs", label: "Journaux" },
  { ancre: "#configuration", label: "Configuration" },
  { ancre: "#communication", label: "Communication" },
  { ancre: "#utilisateurs", label: "Utilisateurs" },
  { ancre: "#mise-a-jour", label: "Mise à jour" },
];
const ongletActif = ref("#jobs");

function naviguerVers(ancre) {
  ongletActif.value = ancre;
  router.replace({ hash: ancre });
}

watch(
  () => route.hash,
  (hash) => {
    const ancre = hash || "#jobs";
    ongletActif.value = onglets.some((o) => o.ancre === ancre)
      ? ancre
      : "#jobs";
  },
  { immediate: true },
);
</script>

<style scoped>
.admin-sections {
  max-width: 56rem;
}
</style>
