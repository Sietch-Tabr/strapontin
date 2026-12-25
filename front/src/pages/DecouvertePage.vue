<template>
  <div>
    <div class="page-entete">
      <h1>Découverte</h1>
      <p class="page-sous-titre">
        Explorez tous les concerts disponibles par département.
      </p>
    </div>

    <div v-if="donnees" class="decouverte-entete">
      <span
        v-if="donnees.derniereSyncRegion"
        class="synchro-info texte-discret"
      >
        Dernière synchro :
        <time :datetime="donnees.derniereSyncRegion">{{
          formaterInstant(donnees.derniereSyncRegion)
        }}</time>
      </span>
      <span v-else class="synchro-info texte-discret">Jamais synchronisé</span>
      <button
        v-if="estAdmin"
        type="button"
        class="bouton bouton-petit bouton-secondaire"
        @click="actualiser"
      >
        <svg class="icone" aria-hidden="true">
          <use href="/icons/lucide-sprite.svg#icon-refresh-cw" />
        </svg>
        Actualiser
      </button>
    </div>

    <div v-if="donnees" class="decouverte-depts">
      <span class="section-libelle">Départements :</span>
      <div class="chips">
        <button
          v-for="dept in donnees.deptsUtilisateur"
          :key="dept"
          type="button"
          class="bouton bouton-bascule bouton-petit"
          :class="{ actif: deptsActifs.includes(dept) }"
          :aria-pressed="deptsActifs.includes(dept)"
          :title="
            syncDepts[dept]
              ? 'Dernière synchro : ' + syncDepts[dept]
              : 'Jamais synchronisé'
          "
          @click="toggleDept(dept)"
        >
          {{ dept }}
        </button>
      </div>
      <p v-if="donnees.deptsUtilisateur.length === 0" class="form-aide">
        Configurez vos départements dans
        <RouterLink to="/parametres#preferences">Paramètres</RouterLink> pour
        les pré-sélectionner.
      </p>
    </div>

    <BoutonFiltres
      v-model:visibles="filtresVisibles"
      :nombre="nbFiltresActifs"
      controle="filtres-decouverte"
    />

    <FormulaireFiltresConcerts
      v-model:q="saisie.q"
      v-model:mois="saisie.mois"
      v-model:genre="saisie.genre"
      v-model:classification="saisie.classification"
      v-model:tri="saisie.tri"
      id-formulaire="filtres-decouverte"
      suffixe-ids="-dec"
      libelle-recherche="Rechercher un artiste ou une salle"
      lien-reinitialiser="/decouverte"
      :visible="filtresVisibles"
      :donnees="donnees"
      @appliquer="appliquerFiltres"
    />

    <p
      v-if="donnees"
      class="page-sous-titre"
      aria-live="polite"
      aria-atomic="true"
    >
      {{ donnees.totalConcerts }} concert{{
        donnees.totalConcerts !== 1 ? "s" : ""
      }}
      trouvé{{ donnees.totalConcerts !== 1 ? "s" : "" }}
    </p>

    <p
      v-for="message in messagesCouverture(departementsSansConcert)"
      :key="message.cle"
      class="alerte alerte-info"
      role="status"
    >
      {{ message.texte }}
    </p>

    <EtatListe
      :chargement="chargement && !donnees"
      :echec="echec"
      message="Impossible de charger les concerts."
      @reessayer="charger"
    />

    <div
      v-if="
        !chargement && !echec && (!donnees || donnees.concerts.length === 0)
      "
      class="etat-vide"
    >
      <p class="etat-vide-titre">Aucun concert avec ces filtres.</p>
      <p v-if="deptsActifs.length === 0" class="etat-vide-texte">
        Sélectionnez un département ci-dessus ou configurez vos départements
        dans
        <RouterLink to="/parametres#preferences">Paramètres</RouterLink>.
      </p>
      <p v-else class="etat-vide-texte">
        <RouterLink to="/decouverte">Réinitialiser les filtres</RouterLink>
      </p>
    </div>

    <div
      v-if="donnees && donnees.concerts.length > 0"
      class="decouverte-conteneur"
    >
      <div class="table-conteneur table-cartes">
        <table>
          <thead>
            <tr>
              <th scope="col">Artiste</th>
              <th scope="col">Date</th>
              <th scope="col">Où</th>
              <th scope="col">Genre</th>
              <th scope="col"><span class="lecteur-ecran">Lien</span></th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="concert in donnees.concerts" :key="concert.id">
              <td data-label="Artiste">
                <span class="concert-artiste">{{ concert.artiste }}</span>
                <BadgesStatutConcert
                  :statut="concert.statut"
                  :date-a-confirmer="concert.dateAConfirmer"
                />
              </td>
              <CelluleDateConcert :date="concert.date" :heure="concert.heure" />
              <CelluleOuConcert :salle="concert.salle" :ville="concert.ville" />
              <td data-label="Genre" :class="{ 'cel-vide': !concert.genre }">
                {{ concert.genre }}
              </td>
              <td data-label="" :class="{ 'cel-vide': !urlHttp(concert.url) }">
                <LienBilletsConcert :url="concert.url" />
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>

    <PaginationListe
      v-if="donnees"
      :page="donnees.page"
      :total-pages="donnees.totalPages"
      @changer="changerPage"
    />
  </div>
</template>

<script setup>
import BoutonFiltres from "../components/BoutonFiltres.vue";
import EtatListe from "../components/EtatListe.vue";
import PaginationListe from "../components/PaginationListe.vue";
import FormulaireFiltresConcerts from "../components/concert/FormulaireFiltresConcerts.vue";
import BadgesStatutConcert from "../components/concert/BadgesStatutConcert.vue";
import CelluleDateConcert from "../components/concert/CelluleDateConcert.vue";
import CelluleOuConcert from "../components/concert/CelluleOuConcert.vue";
import LienBilletsConcert from "../components/concert/LienBilletsConcert.vue";
import { appelApi } from "../utils/api.js";
import { urlHttp } from "../utils/liens.js";
import { useDepartementsSansConcert } from "../composables/useDepartementsSansConcert.js";
defineOptions({ name: "DecouvertePage" });

import { computed, onMounted, onUnmounted } from "vue";
import { useRoute, useRouter } from "vue-router";
import { formaterInstant } from "../composables/useDates.js";
import { useToasts } from "../composables/useToasts.js";
import { sessionRef } from "../composables/useSession.js";
import { useListeConcertsFiltree } from "../composables/useListeConcertsFiltree.js";

const route = useRoute();
const router = useRouter();
const { afficherToast } = useToasts();

const {
  chargement,
  charger,
  echec,
  donnees,
  filtresVisibles,
  saisie,
  nbFiltresActifs,
  appliquerFiltres,
  changerPage,
} = useListeConcertsFiltree({
  url: "/api/decouverte",
  ajouterParametres(params) {
    deptsActifs.value.forEach((d) => params.append("dept", d));
  },
});

import { messagesCouverture } from "../utils/couverture.js";
const { departementsSansConcert, chargerDepartementsSansConcert } =
  useDepartementsSansConcert();
onMounted(chargerDepartementsSansConcert);

const deptsActifs = computed(() => {
  const d = route.query.dept;
  if (!d) return [];
  return Array.isArray(d) ? d : [d];
});

const syncDepts = computed(() => {
  if (!donnees.value?.syncParDept) return {};
  return Object.fromEntries(
    donnees.value.syncParDept
      .filter((s) => s.derniereExec)
      .map((s) => [s.dept, formaterInstant(s.derniereExec)]),
  );
});

// Cycle de vie du composant (démontage), distinct de controleurActuel, propre au fetch de la
// liste de concerts.
const controleurComposant = new AbortController();

function toggleDept(dept) {
  const q = { ...route.query };
  delete q.page;
  const actuel = deptsActifs.value;
  const nouveau = actuel.includes(dept)
    ? actuel.filter((d) => d !== dept)
    : [...actuel, dept];
  if (nouveau.length > 0) {
    q.dept = nouveau;
  } else {
    delete q.dept;
  }
  router.push({ query: q });
}

// La récupération d'un département coûte du quota Ticketmaster : réservée aux admins.
const estAdmin = computed(() => sessionRef.value?.role === "admin");

async function actualiser() {
  try {
    const rep = await appelApi("/api/decouverte/fetcher", {
      method: "POST",
      signal: controleurComposant.signal,
    });
    if (!rep.ok) throw new Error();
    afficherToast(
      "Synchronisation déclenchée : résultats mis à jour dans quelques minutes.",
      "succes",
    );
  } catch (e) {
    if (e.name === "AbortError") return;
    afficherToast("Impossible de déclencher la synchronisation.", "erreur");
  }
}

onUnmounted(() => controleurComposant.abort());
</script>

<style scoped>
.decouverte-entete {
  display: flex;
  align-items: center;
  gap: var(--espace-8);
  margin-bottom: var(--espace-8);
  flex-wrap: wrap;
}

.decouverte-depts {
  margin-bottom: var(--espace-8);
}
</style>
