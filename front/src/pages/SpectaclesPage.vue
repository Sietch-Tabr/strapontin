<template>
  <div>
    <div class="page-entete">
      <h1>Mes spectacles</h1>
      <p class="page-sous-titre">
        Tous les concerts à venir de vos artistes et de vos salles, à filtrer
        par source, période ou état.
      </p>
    </div>
    <p v-if="donnees" class="texte-secondaire" role="status">
      {{ donnees.totalConcerts }} concert{{
        donnees.totalConcerts !== 1 ? "s" : ""
      }}
      à venir
    </p>

    <div class="chips">
      <button
        type="button"
        class="bouton bouton-bascule bouton-petit"
        :class="{ actif: sourceArtistesActive }"
        :aria-pressed="sourceArtistesActive"
        @click="toggleSource('artistes')"
      >
        Mes artistes
      </button>
      <button
        type="button"
        class="bouton bouton-bascule bouton-petit"
        :class="{ actif: sourceSallesActive }"
        :aria-pressed="sourceSallesActive"
        @click="toggleSource('salles')"
      >
        Mes salles
      </button>
      <button
        type="button"
        class="bouton bouton-bascule bouton-petit"
        :class="{ actif: quinzaineActive }"
        :aria-pressed="quinzaineActive"
        @click="toggleQuinzaine"
      >
        15 prochains jours
      </button>
      <button
        type="button"
        class="bouton bouton-bascule bouton-petit"
        :class="{ actif: masquesActive }"
        :aria-pressed="masquesActive"
        @click="toggleMasques"
      >
        Masqués
      </button>
      <button
        type="button"
        class="bouton bouton-bascule bouton-petit"
        :class="{ actif: indisponiblesActive }"
        :aria-pressed="indisponiblesActive"
        @click="toggleIndisponibles"
      >
        Indisponibles
      </button>
    </div>

    <div
      v-if="quinzaineActive && !!route.query.mois"
      class="alerte alerte-info"
      role="status"
    >
      Le filtre « 15 prochains jours » et le filtre par mois sont actifs
      simultanément : les résultats affichés correspondent à leur intersection.
    </div>

    <div class="filtres-bascule">
      <button
        id="btn-filtres-vue"
        type="button"
        class="bouton bouton-secondaire bouton-petit"
        :aria-expanded="filtresVisibles ? 'true' : 'false'"
        aria-controls="filtres-spectacles"
        @click="filtresVisibles = !filtresVisibles"
      >
        <svg class="icone" aria-hidden="true">
          <use href="/icons/lucide-sprite.svg#icon-sliders-horizontal" />
        </svg>
        <span
          >Filtres{{ nbFiltresActifs > 0 ? " · " + nbFiltresActifs : "" }}</span
        >
      </button>
    </div>

    <FormulaireFiltresConcerts
      v-model:q="qLocal"
      v-model:mois="moisLocal"
      v-model:genre="genreLocal"
      v-model:classification="classificationLocal"
      v-model:tri="triLocal"
      id-formulaire="filtres-spectacles"
      suffixe-ids=""
      libelle-recherche="Rechercher un artiste"
      lien-reinitialiser="/spectacles"
      :visible="filtresVisibles"
      :donnees="donnees"
      @appliquer="appliquerFiltres"
    />

    <EtatChargement v-if="chargement && !donnees" />

    <div v-if="donnees && donnees.concerts.length === 0" class="etat-vide">
      <p v-if="!donnees.aSuivi" class="etat-vide-titre">
        Aucun artiste ni salle suivi.
      </p>
      <p v-else class="etat-vide-titre">Aucun concert avec ces filtres.</p>
      <p v-if="!donnees.aSuivi" class="etat-vide-texte">
        <RouterLink to="/artistes">Ajouter des artistes</RouterLink> ou
        <RouterLink to="/salles">des salles</RouterLink> pour commencer.
      </p>
      <p v-else class="etat-vide-texte">
        <RouterLink to="/spectacles">Réinitialiser les filtres</RouterLink>
      </p>
    </div>

    <div
      v-if="donnees && donnees.concerts.length > 0"
      class="spectacles-conteneur"
    >
      <div class="table-conteneur table-cartes">
        <table>
          <thead>
            <tr>
              <th scope="col">Artiste</th>
              <th scope="col">Date</th>
              <th scope="col">Où</th>
              <th scope="col"><span class="lecteur-ecran">Actions</span></th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="concert in donnees.concerts" :key="concert.id">
              <td data-label="Artiste">
                <span class="concert-artiste">{{ concert.artiste }}</span>
                <span v-if="concert.estNew" class="badge badge-nouveau"
                  >Nouveau</span
                >
                <BadgesStatutConcert
                  :statut="concert.statut"
                  :date-a-confirmer="concert.dateAConfirmer"
                />
                <span
                  v-if="concert.statut === 'presale'"
                  class="badge badge-prevente"
                  >{{
                    concert.presaleDebut
                      ? "Prévente le " + formaterPresale(concert.presaleDebut)
                      : "Prévente"
                  }}</span
                >
                <span
                  v-if="concert.informationNonConfirmee"
                  class="badge badge-a-verifier"
                  title="Ce concert n'a plus été retrouvé lors des dernières vérifications automatiques : à confirmer avant de se déplacer."
                  >À vérifier</span
                >
              </td>
              <CelluleDateConcert :date="concert.date" :heure="concert.heure" />
              <CelluleOuConcert :salle="concert.salle" :ville="concert.ville" />
              <td data-label="" class="actions-cellule">
                <LienBilletsConcert :url="concert.url" />
                <button
                  v-if="masquesActive"
                  type="button"
                  class="bouton bouton-petit bouton-texte"
                  @click="demasquerConcert(concert)"
                >
                  Réafficher
                </button>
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
import PaginationListe from "../components/PaginationListe.vue";
import FormulaireFiltresConcerts from "../components/concert/FormulaireFiltresConcerts.vue";
import BadgesStatutConcert from "../components/concert/BadgesStatutConcert.vue";
import CelluleDateConcert from "../components/concert/CelluleDateConcert.vue";
import CelluleOuConcert from "../components/concert/CelluleOuConcert.vue";
import LienBilletsConcert from "../components/concert/LienBilletsConcert.vue";
import { appelApi } from "../utils/api.js";
defineOptions({ name: "SpectaclesPage" });

import { computed, onUnmounted } from "vue";
import { useRoute, useRouter } from "vue-router";
import { useToasts } from "../composables/useToasts.js";
import {
  choixExplicite,
  indisponiblesAffiches,
  messageSansAjout,
  valeurApresBascule,
} from "../utils/filtreIndisponibles.js";
import EtatChargement from "../components/EtatChargement.vue";
import { useListeConcertsFiltree } from "../composables/useListeConcertsFiltree.js";

const route = useRoute();
const router = useRouter();
const { afficherToast } = useToasts();

const {
  chargement,
  donnees,
  filtresVisibles,
  qLocal,
  moisLocal,
  genreLocal,
  classificationLocal,
  triLocal,
  nbFiltresActifs,
  appliquerFiltres,
  changerPage,
} = useListeConcertsFiltree({
  url: "/api/spectacles",
  messageErreur: "Impossible de charger les spectacles.",
  ajouterParametres(params) {
    if (quinzaineActive.value) params.set("quinzaine", "true");
    if (masquesActive.value) params.set("masques", "true");
    sources.value.forEach((s) => params.append("source", s));
    const indisponibles = choixExplicite(route.query.indisponibles);
    if (indisponibles) params.set("indisponibles", indisponibles);
  },
});

const sources = computed(() => {
  const s = route.query.source;
  if (!s) return [];
  return Array.isArray(s) ? s : [s];
});

const sourceArtistesActive = computed(
  () => sources.value.includes("artistes") && !sources.value.includes("salles"),
);
const sourceSallesActive = computed(
  () => !sources.value.includes("artistes") && sources.value.includes("salles"),
);
const quinzaineActive = computed(() => route.query.quinzaine === "true");
const masquesActive = computed(() => route.query.masques === "true");
const indisponiblesActive = computed(() =>
  indisponiblesAffiches(route.query.indisponibles, donnees.value),
);

const controleurComposant = new AbortController();

function toggleSource(source) {
  const q = { ...route.query };
  delete q.page;
  const active =
    source === "artistes"
      ? sourceArtistesActive.value
      : sourceSallesActive.value;
  if (active) {
    delete q.source;
  } else {
    q.source = source;
  }
  router.push({ query: q });
}

function toggleQuinzaine() {
  const q = { ...route.query };
  delete q.page;
  if (quinzaineActive.value) {
    delete q.quinzaine;
  } else {
    q.quinzaine = "true";
  }
  router.push({ query: q });
}

function toggleMasques() {
  const q = { ...route.query };
  delete q.page;
  if (masquesActive.value) {
    delete q.masques;
  } else {
    q.masques = "true";
  }
  router.push({ query: q });
}

function toggleIndisponibles() {
  const q = { ...route.query };
  delete q.page;
  const message = messageSansAjout(indisponiblesActive.value, donnees.value);
  if (message) afficherToast(message, "info");
  q.indisponibles = valeurApresBascule(indisponiblesActive.value);
  router.push({ query: q });
}

async function demasquerConcert(concert) {
  try {
    const rep = await appelApi(`/api/spectacles/matches/${concert.id}`, {
      method: "PATCH",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ masquer: false }),
      signal: controleurComposant.signal,
    });
    if (!rep.ok) throw new Error();
    donnees.value = {
      ...donnees.value,
      concerts: donnees.value.concerts.filter((c) => c !== concert),
      totalConcerts: donnees.value.totalConcerts - 1,
    };
  } catch (e) {
    if (e.name === "AbortError") return;
    afficherToast("Impossible de réafficher ce concert.", "erreur");
  }
}

function formaterPresale(instantIso) {
  if (!instantIso) return "";
  // Les préventes ouvrent à l'heure de Paris, quel que soit le fuseau de l'appareil.
  return new Date(instantIso).toLocaleDateString("fr-FR", {
    day: "2-digit",
    month: "2-digit",
    timeZone: "Europe/Paris",
  });
}

onUnmounted(() => controleurComposant.abort());
</script>

<style scoped>
.actions-cellule {
  vertical-align: middle;
  text-align: right;
  white-space: nowrap;
}

.actions-cellule > * {
  display: inline-flex;
  align-items: center;
  vertical-align: middle;
}

.actions-cellule > * + * {
  margin-left: var(--espace-3);
}
</style>
