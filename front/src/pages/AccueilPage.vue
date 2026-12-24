<template>
  <div>
    <div class="page-entete">
      <h1>Accueil</h1>
    </div>

    <!-- Hors de la chaîne d'états : un filtre en échec doit pouvoir être retiré. -->
    <div v-if="donnees || echec" class="chips">
      <button
        type="button"
        class="bouton bouton-bascule bouton-petit"
        :class="{ actif: filtreNouveau }"
        :aria-pressed="filtreNouveau"
        @click="basculerFiltre('nouveau')"
      >
        Nouveau
      </button>
      <button
        type="button"
        class="bouton bouton-bascule bouton-petit"
        :class="{ actif: filtreIndisponibles }"
        :aria-pressed="filtreIndisponibles"
        @click="basculerFiltre('indisponibles')"
      >
        Indisponibles
      </button>
      <button
        type="button"
        class="bouton bouton-bascule bouton-petit"
        :class="{ actif: filtreMasques }"
        :aria-pressed="filtreMasques"
        @click="basculerFiltre('masques')"
      >
        Masqués
      </button>
    </div>

    <EtatChargement v-if="chargement" />

    <EchecChargement
      v-else-if="echec"
      message="Impossible de charger les concerts."
      @reessayer="charger"
    />

    <template v-else-if="donnees">
      <div v-if="donnees.artistesGroupes.length === 0" class="etat-vide">
        <template v-if="donnees.nbArtistes === 0 && donnees.nbSalles === 0">
          <p class="etat-vide-titre">Bienvenue sur Strapontin !</p>
          <p class="etat-vide-texte">
            Ajoutez des artistes ou des salles pour découvrir vos prochains
            concerts.
          </p>
          <div class="etat-vide-actions">
            <RouterLink to="/artistes" class="bouton bouton-primaire"
              >Ajouter des artistes</RouterLink
            >
            <RouterLink to="/salles" class="bouton bouton-secondaire"
              >Ajouter des salles</RouterLink
            >
          </div>
        </template>
        <p v-else-if="filtreMasques" class="etat-vide-titre">
          Aucun concert masqué.
        </p>
        <p v-else-if="filtreNouveau" class="etat-vide-titre">
          Aucun nouveau concert.
        </p>
        <template v-else>
          <template v-if="!filtreIndisponibles && donnees.nbIndisponibles > 0">
            <p class="etat-vide-titre">Aucun concert avec ces filtres.</p>
            <p class="etat-vide-texte">
              Essayez d'inclure les concerts indisponibles ci-dessus.
            </p>
          </template>
          <template v-else>
            <p class="etat-vide-titre">Aucun concert pour l'instant.</p>
            <p class="etat-vide-texte">
              Vos artistes et salles sont suivis : les concerts apparaîtront au
              prochain rafraîchissement.
            </p>
          </template>
        </template>
      </div>

      <div v-else class="concert-groupes">
        <div
          v-for="groupe in donnees.artistesGroupes"
          :id="'artiste-' + groupe.artisteNorm"
          :key="groupe.artisteNorm"
          class="concert-groupe cadre cadre-fond"
        >
          <div class="groupe-entete">
            <div class="groupe-titre">
              <span class="groupe-artiste">{{ groupe.artiste }}</span>
              <span v-if="groupe.estTournee" class="badge badge-tournee">
                Tournée · {{ groupe.concerts.length }} dates
              </span>
              <span v-if="groupe.estNew" class="badge badge-nouveau"
                >Nouveau</span
              >
            </div>
            <button
              v-if="!filtreMasques"
              type="button"
              class="bouton bouton-texte bouton-mini groupe-action"
              :aria-label="'Masquer tous les concerts de ' + groupe.artiste"
              @click="masquerGroupe(groupe)"
            >
              Masquer
            </button>
            <button
              v-else
              type="button"
              class="bouton bouton-texte bouton-mini groupe-action"
              :aria-label="'Réafficher tous les concerts de ' + groupe.artiste"
              @click="demasquerGroupe(groupe)"
            >
              Réafficher
            </button>
          </div>

          <div class="groupe-dates">
            <div
              v-for="concert in groupe.concerts"
              :key="concert.id"
              class="concert-ligne"
            >
              <div class="concert-info">
                <p
                  :class="
                    groupe.estTournee
                      ? 'concert-date-principale'
                      : 'concert-date-secondaire texte-secondaire'
                  "
                >
                  <time :datetime="concert.date">{{
                    formaterAvecHeure(concert.date, concert.heure)
                  }}</time>
                  <span v-if="concert.estNew" class="badge badge-nouveau"
                    >Nouveau</span
                  >
                  <BadgeDateAConfirmer v-if="concert.dateAConfirmer" />
                  <span
                    v-if="concert.statut === 'cancelled'"
                    class="badge badge-annule"
                    >Annulé</span
                  >
                  <span
                    v-if="
                      concert.statut === 'rescheduled' ||
                      concert.statut === 'postponed'
                    "
                    class="badge badge-reporte"
                    >Reporté</span
                  >
                  <span
                    v-if="concert.statut === 'offsale'"
                    class="badge badge-complet"
                    >Complet</span
                  >
                  <span
                    v-if="concert.statut === 'presale'"
                    class="badge badge-prevente"
                    >Prévente</span
                  >
                </p>
                <p class="concert-lieu texte-discret">
                  {{ concert.salle
                  }}{{ concert.ville ? " · " + concert.ville : "" }}
                </p>
                <p
                  v-if="concert.teteDAffiche"
                  class="concert-lieu texte-discret"
                >
                  Avec {{ concert.teteDAffiche }}
                </p>
              </div>
              <div class="concert-actions">
                <a
                  v-if="urlHttp(concert.url)"
                  :href="urlHttp(concert.url)"
                  target="_blank"
                  rel="noopener noreferrer"
                  class="bouton bouton-secondaire bouton-petit"
                  >Billets</a
                >
                <button
                  v-if="filtreMasques"
                  type="button"
                  class="bouton bouton-texte bouton-mini"
                  aria-label="Réafficher ce concert"
                  @click="demasquerConcert(concert, groupe)"
                >
                  Réafficher
                </button>
                <button
                  v-else
                  type="button"
                  class="bouton bouton-texte bouton-mini"
                  aria-label="Masquer ce concert"
                  @click="masquerConcert(concert, groupe)"
                >
                  Masquer
                </button>
              </div>
            </div>
          </div>
        </div>
      </div>
    </template>
    <DialogueConfirmation ref="dialogueConfirmation" />
  </div>
</template>

<script setup>
import EchecChargement from "../components/EchecChargement.vue";
import { retireSeulementAncre } from "../utils/scrollBehavior.js";
import { sansConcert, sansGroupe } from "../utils/retraitConcerts.js";
import { appelApi, ENTETE_DONNEES_EN_CACHE, lireJson } from "../utils/api.js";
defineOptions({ name: "AccueilPage" });

import {
  ref,
  shallowRef,
  computed,
  watch,
  onMounted,
  onUnmounted,
  nextTick,
} from "vue";
import EtatChargement from "../components/EtatChargement.vue";
import BadgeDateAConfirmer from "../components/concert/BadgeDateAConfirmer.vue";
import { urlHttp } from "../utils/liens.js";
import DialogueConfirmation from "../components/DialogueConfirmation.vue";
import { useRoute, useRouter } from "vue-router";
import { formaterAvecHeure } from "../composables/useDates.js";
import { useToasts } from "../composables/useToasts.js";
import { useSession, sessionInitialisee } from "../composables/useSession.js";
import {
  choixExplicite,
  indisponiblesAffiches,
  messageSansAjout,
  valeurApresBascule,
} from "../utils/filtreIndisponibles.js";

const route = useRoute();
const router = useRouter();
const { afficherToast } = useToasts();
const { chargerSession, reinitialiserNouveau } = useSession();

const donnees = shallowRef(null);
const dialogueConfirmation = ref(null);
// Vrai dès le montage : un titre seul, sans roue ni liste, n'est jamais un état affichable.
const chargement = ref(true);

const filtreNouveau = computed(() => route.query.nouveau === "true");
const filtreIndisponibles = computed(() =>
  indisponiblesAffiches(route.query.indisponibles, donnees.value),
);
const filtreMasques = computed(() => route.query.masques === "true");

const controleurComposant = new AbortController();

// Un nouvel appel annule le chargement précédent : deux requêtes concurrentes
// appliqueraient leurs résultats dans le désordre.
let controleurActuel = null;

// Retourne vrai quand la liste vient du serveur (pas d'une copie locale) : seule une liste
// réellement affichée peut être marquée comme vue.
const echec = ref(false);

async function charger() {
  controleurActuel?.abort();
  const controleur = new AbortController();
  controleurActuel = controleur;
  chargement.value = true;
  try {
    const params = new URLSearchParams();
    if (filtreNouveau.value) params.set("nouveau", "true");
    const indisponibles = choixExplicite(route.query.indisponibles);
    if (indisponibles) params.set("indisponibles", indisponibles);
    if (filtreMasques.value) params.set("masques", "true");
    const rep = await appelApi("/api/accueil?" + params, {
      signal: controleur.signal,
    });
    // Au démarrage PWA, cet appel peut partir avant la confirmation de la session (401
    // transitoire, pas une panne) : pas de toast, comme App.vue pour ses appels de montage.
    if (rep.status === 401) return false;
    if (!rep.ok) throw new Error();
    donnees.value = await lireJson(rep);
    echec.value = false;
    return !rep.headers.has(ENTETE_DONNEES_EN_CACHE);
  } catch (e) {
    if (e.name === "AbortError") return false;
    donnees.value = null;
    echec.value = true;
    return false;
  } finally {
    if (controleurActuel === controleur) chargement.value = false;
  }
}

function basculerFiltre(filtre) {
  const q = { ...route.query };
  if (filtre === "nouveau") {
    q.nouveau === "true" ? delete q.nouveau : (q.nouveau = "true");
  } else if (filtre === "indisponibles") {
    const message = messageSansAjout(filtreIndisponibles.value, donnees.value);
    if (message) afficherToast(message, "info");
    q.indisponibles = valeurApresBascule(filtreIndisponibles.value);
  } else if (filtre === "masques") {
    q.masques === "true" ? delete q.masques : (q.masques = "true");
  }
  router.push({ query: q });
}

// Le groupe reçu peut dater d'avant un premier retrait, qui l'a remplacé par une copie.
function groupeActuel(groupe) {
  return (
    donnees.value.artistesGroupes.find(
      (g) => g.artisteId === groupe.artisteId && g.artiste === groupe.artiste,
    ) ?? groupe
  );
}

async function masquerConcert(concert, groupe) {
  const confirme = await dialogueConfirmation.value?.demander({
    titre: "Masquer ce concert ?",
    message: `Le concert de ${groupe.artiste} du ${formaterAvecHeure(concert.date, concert.heure)} (${concert.salle}) ne s'affichera plus. Vous pourrez le réafficher depuis le filtre « Masqués ».`,
    action: "Masquer",
  });
  if (!confirme) return;
  try {
    const rep = await appelApi(`/api/spectacles/matches/${concert.id}`, {
      method: "PATCH",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ masquer: true }),
      signal: controleurComposant.signal,
    });
    if (!rep.ok) throw new Error();
    donnees.value = sansConcert(donnees.value, groupeActuel(groupe), concert);
  } catch (e) {
    if (e.name === "AbortError") return;
    afficherToast("Impossible de masquer ce concert.", "erreur");
  }
}

async function demasquerConcert(concert, groupe) {
  try {
    const rep = await appelApi(`/api/spectacles/matches/${concert.id}`, {
      method: "PATCH",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ masquer: false }),
      signal: controleurComposant.signal,
    });
    if (!rep.ok) throw new Error();
    donnees.value = sansConcert(donnees.value, groupeActuel(groupe), concert);
  } catch (e) {
    if (e.name === "AbortError") return;
    afficherToast("Impossible de réafficher ce concert.", "erreur");
  }
}

// artisteId plutôt qu'artisteNorm : artiste_norm peut diverger entre les concerts d'un même
// artiste selon la source, artisteId couvre donc tout le groupe affiché.
async function masquerGroupe(groupe) {
  const confirme = await dialogueConfirmation.value?.demander({
    titre: `Masquer tous les concerts de ${groupe.artiste} ?`,
    message:
      "Tous ses concerts à venir déjà connus ne s'afficheront plus. Vous pourrez les réafficher depuis le filtre « Masqués ».",
    action: "Masquer",
  });
  if (!confirme) return;
  try {
    const rep = await appelApi("/api/spectacles/masquer-artiste", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ artisteId: groupe.artisteId }),
      signal: controleurComposant.signal,
    });
    if (!rep.ok) throw new Error();
    donnees.value = sansGroupe(donnees.value, groupeActuel(groupe));
  } catch (e) {
    if (e.name === "AbortError") return;
    afficherToast("Impossible de masquer cet artiste.", "erreur");
  }
}

async function demasquerGroupe(groupe) {
  try {
    const rep = await appelApi("/api/spectacles/demasquer-artiste", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ artisteId: groupe.artisteId }),
      signal: controleurComposant.signal,
    });
    if (!rep.ok) throw new Error();
    donnees.value = sansGroupe(donnees.value, groupeActuel(groupe));
  } catch (e) {
    if (e.name === "AbortError") return;
    afficherToast("Impossible de réafficher cet artiste.", "erreur");
  }
}

async function scrollVersAncre() {
  const ancre = route.query.ancre;
  if (!ancre) return;
  await nextTick();
  document
    .getElementById(String(ancre))
    ?.scrollIntoView({ behavior: "smooth" });
  // retire l'ancre de l'URL une fois le scroll effectué : sinon basculerFiltre la
  // conserve par spread et chaque changement de filtre suivant re-déclenche le scroll forcé.
  const q = { ...route.query };
  delete q.ancre;
  router.replace({ query: q });
}

watch(
  () => ({ path: route.path, query: route.query }),
  async (apres, avant) => {
    if (retireSeulementAncre(avant, apres)) return;
    await charger();
    await scrollVersAncre();
  },
  { deep: true },
);

// Après l'affichage de la liste : le marquage ne retarde ni ne modifie jamais ce qui est affiché.
async function marquerVus() {
  try {
    const rep = await appelApi("/api/accueil/marquer-vus", {
      method: "POST",
      signal: controleurComposant.signal,
    });
    await rep.arrayBuffer();
    if (rep.ok) reinitialiserNouveau();
  } catch (_) {
    // un badge « nouveau » resté un cycle de plus n'est pas grave
  }
}

onMounted(async () => {
  const listeAffichee = await charger();
  if (listeAffichee) marquerVus();
  else if (!sessionInitialisee.value) chargerSession();
  await scrollVersAncre();
});

onUnmounted(() => {
  controleurComposant.abort();
  controleurActuel?.abort();
});
</script>

<style scoped>
.concert-groupes {
  display: flex;
  flex-direction: column;
  gap: var(--espace-8);
  max-width: 42rem;
}

.concert-groupe {
  overflow: hidden;
}

.groupe-entete {
  display: flex;
  align-items: flex-start;
  gap: var(--espace-4);
  padding: var(--espace-6) var(--espace-8);
  border-bottom: 1px solid var(--border);
  background: var(--bg-muted);
}

/* Nom et badges se replient entre eux, l'action reste toujours à droite. */
.groupe-titre {
  display: flex;
  flex: 1;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--espace-2) var(--espace-4);
  min-width: 0;
}

.groupe-action {
  flex-shrink: 0;
  margin-left: auto;
}

.groupe-artiste {
  font-weight: 600;
}

.concert-ligne {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: var(--espace-6) var(--espace-8);
  border-bottom: 1px solid var(--border);
  transition: background 0.15s;
}

.concert-ligne:hover {
  background: var(--bg-muted);
}

.concert-ligne:last-child {
  border-bottom: none;
}

.concert-info {
  min-width: 0;
  flex: 1;
}

.concert-date-principale {
  font-size: var(--texte-m);
  font-weight: 500;
}

.concert-lieu {
  margin-top: var(--espace-2);
  white-space: normal;
  overflow: visible;
  text-overflow: ellipsis;
}

@media (width >= 1025px) {
  .concert-lieu {
    white-space: nowrap;
    overflow: hidden;
  }
}

.concert-actions {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: var(--espace-2);
  margin-left: var(--espace-6);
  flex-shrink: 0;
}

.etat-vide-actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: var(--espace-6);
  margin-top: var(--espace-12);
}
</style>
