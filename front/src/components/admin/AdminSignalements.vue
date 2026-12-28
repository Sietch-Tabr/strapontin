<template>
  <section id="signalements" class="admin-section">
    <div class="param-bloc">
      <h3 ref="titre" class="param-libelle" tabindex="-1">
        Anomalies détectées
      </h3>
      <p class="param-aide">
        Incohérences relevées par les contrôles automatiques. Chacune se corrige
        ici ; une anomalie corrigée disparaît aussitôt.
      </p>
      <div class="vues" role="group" aria-label="Anomalies à afficher">
        <button
          v-for="v in VUES"
          :key="v.code"
          type="button"
          class="bouton bouton-bascule bouton-petit"
          :class="{ actif: vue === v.code }"
          :aria-pressed="vue === v.code ? 'true' : 'false'"
          @click="choisirVue(v.code)"
        >
          {{ v.libelle }} ({{ totaux[v.total] }})
        </button>
      </div>
      <p
        v-if="!chargement && !echec && !signalements.length"
        class="etat-vide-texte"
      >
        {{ VUES.find((v) => v.code === vue).vide }}
      </p>
      <EtatChargement v-if="chargement" />
      <EchecChargement
        v-else-if="echec"
        message="Impossible de charger les anomalies."
        @reessayer="charger()"
      />
      <ul v-else-if="signalements.length" class="liste-signalements">
        <CarteSignalement
          v-for="s in signalements"
          :key="s.categorie + s.id"
          :signalement="s"
          :catalogue="catalogue"
          @agir="(action, valeur) => agir(s, action, valeur)"
        />
      </ul>

      <PaginationListe
        admin
        :page="page"
        :total-pages="totalPages"
        :total="total"
        libelle-total="anomalies"
        @changer="allerPage"
      />
    </div>

    <DialogueRepartitionSalle ref="repartition" @reparti="relire" />
    <DialogueFichesSignalement
      ref="fiches"
      :envoyer="poster"
      :confirmer="confirmerAnnulation"
    />
    <DialogueLocalisationSalle ref="localisation" :envoyer="poster" />
    <DialogueMotifSignalement ref="motif" :envoyer="poster" />
    <DialogueConfirmation ref="dialogueConfirmation" />
  </section>
</template>

<script setup>
defineOptions({ name: "AdminSignalements" });

import { nextTick, onMounted, onUnmounted, ref, shallowRef } from "vue";
import DialogueConfirmation from "../DialogueConfirmation.vue";
import EchecChargement from "../EchecChargement.vue";
import EtatChargement from "../EtatChargement.vue";
import PaginationListe from "../PaginationListe.vue";
import CarteSignalement from "./CarteSignalement.vue";
import DialogueFichesSignalement from "./DialogueFichesSignalement.vue";
import DialogueLocalisationSalle from "./DialogueLocalisationSalle.vue";
import DialogueMotifSignalement from "./DialogueMotifSignalement.vue";
import DialogueRepartitionSalle from "./DialogueRepartitionSalle.vue";
import { useToasts } from "../../composables/useToasts.js";
import { appelApi, lireJson } from "../../utils/api.js";
import { pageVidee } from "../../utils/pageVidee.js";
import { decisionFiches, libelleEntite } from "../../utils/signalements.js";

const VUES = [
  {
    code: "A_TRAITER",
    libelle: "À traiter",
    total: "aTraiter",
    vide: "Aucune anomalie en attente.",
  },
  {
    code: "AUTOMATIQUES",
    libelle: "Se referment seules",
    total: "automatiques",
    vide: "Aucune anomalie en cours de fermeture.",
  },
  {
    code: "TRAITES",
    libelle: "Traitées",
    total: "traites",
    vide: "Aucune décision ces 30 derniers jours.",
  },
];

const emit = defineEmits(["voir-fiche", "comparer"]);

const { afficherToast } = useToasts();

const vue = ref("A_TRAITER");
const chargement = ref(true);
const echec = ref(false);
const signalements = shallowRef([]);
const catalogue = shallowRef([]);
const totaux = shallowRef({ aTraiter: 0, automatiques: 0, traites: 0 });
const page = ref(0);
const totalPages = ref(1);
const total = ref(0);
const titre = ref(null);
const repartition = ref(null);
const fiches = ref(null);
const localisation = ref(null);
const motif = ref(null);
const dialogueConfirmation = ref(null);
const demontage = new AbortController();
let lecture = null;
let decisionEnCours = false;

async function charger(discret = false) {
  lecture?.abort();
  const courante = new AbortController();
  lecture = courante;
  chargement.value = !discret;
  echec.value = false;
  try {
    const rep = await appelApi(
      `/api/admin/signalements?vue=${vue.value}&page=${page.value}`,
      { signal: courante.signal },
    );
    if (rep.ok) {
      const data = await lireJson(rep);
      if (courante.signal.aborted) return;
      if (afficher(data)) return charger();
    } else {
      echec.value = true;
    }
  } catch (e) {
    if (e.name === "AbortError") return;
    echec.value = true;
  }
  if (lecture === courante) chargement.value = false;
}

// La liste reste affichée pendant la relecture : position et focus sont gardés ; le focus
// d'une carte disparue revient au titre.
async function relire() {
  await charger(true);
  await nextTick();
  if (document.activeElement === document.body) titre.value?.focus();
}

// Vrai quand la dernière page vient d'être vidée : il faut lire la précédente.
function afficher(data) {
  signalements.value = data.signalements;
  catalogue.value = data.catalogue;
  totaux.value = data.totaux;
  page.value = data.page;
  totalPages.value = data.totalPages;
  total.value = data.total;
  const precedente = pageVidee(
    signalements.value.length,
    page.value,
    totalPages.value,
  );
  if (precedente === null) return false;
  page.value = precedente;
  return true;
}

function allerPage(n) {
  page.value = Math.max(0, Math.min(n, totalPages.value - 1));
  charger();
}

function choisirVue(code) {
  if (vue.value === code) return;
  vue.value = code;
  page.value = 0;
  charger();
}

/// @param chemin suite de l'adresse des signalements
/// @param messageSucces message affiché une fois la décision enregistrée
/// @param corps objet envoyé en JSON, absent pour une décision sans paramètre
/// @return vrai si le serveur a accepté la décision
async function poster(chemin, messageSucces, corps) {
  try {
    const rep = await appelApi(`/api/admin/signalements/${chemin}`, {
      method: "POST",
      signal: demontage.signal,
      ...(corps && {
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(corps),
      }),
    });
    if (rep.ok) {
      afficherToast(messageSucces, "succes");
      relire();
      return true;
    }
    const data = await lireJson(rep);
    // Déjà traité ou disparu : la carte affichée est périmée.
    if (rep.status === 404) relire();
    afficherToast(
      data.erreur || "Impossible d'enregistrer la décision.",
      "erreur",
    );
  } catch (e) {
    if (e.name !== "AbortError")
      afficherToast(
        "Impossible d'enregistrer la décision. Vérifiez votre connexion et réessayez.",
        "erreur",
      );
  }
  return false;
}

function confirmerAnnulation(nombre) {
  return dialogueConfirmation.value.demander({
    titre: `${decisionFiches("ANNULER", nombre).faire} ?`,
    message:
      "Les utilisateurs verront ces séances annulées. La décision s'annule depuis « Traitées ».",
    action: "Confirmer",
  });
}

async function deciderFiches(s, decision) {
  const { valeurs } = s.recommandation;
  if (decision === "ANNULER" && !(await confirmerAnnulation(valeurs.length)))
    return;
  return poster(
    `${s.id}/fiches`,
    decisionFiches(decision, valeurs.length).fait,
    { decision, fiches: valeurs },
  );
}

async function alignerPosition(s) {
  const confirme = await dialogueConfirmation.value.demander({
    titre: "Aligner la position sur Wikidata ?",
    message: `La position de ${libelleEntite(s.entite)} deviendra celle de son élément Wikidata, puis sera réalignée chaque nuit. À faire seulement si l'élément désigne bien cette salle.`,
    action: "Aligner",
  });
  if (confirme)
    return poster(
      `${s.id}/element-wikidata/aligner`,
      "Position alignée sur Wikidata.",
    );
}

const ACTIONS = {
  fiches: (s) => fiches.value.ouvrir(s),
  deciderFiches,
  localiser: (s) => localisation.value.ouvrir(s),
  commune: (s, ville) =>
    poster(`${s.id}/localisation`, "Commune enregistrée.", { ville }),
  plusieursScenes: (s) =>
    poster(`${s.id}/plusieurs-scenes`, "Salle déclarée à plusieurs scènes."),
  confirmerElement: (s) =>
    poster(`${s.id}/element-wikidata/confirmer`, "Élément confirmé."),
  ecarterElement: (s) =>
    poster(`${s.id}/element-wikidata/ecarter`, "Élément écarté."),
  aligner: alignerPosition,
  comparer: (s) => emit("comparer", [s.entite.id, s.autreSalle.id]),
  repartir: (s) =>
    repartition.value.ouvrir({ id: s.entite.id, nom: s.entite.nom }),
  fauxPositif: (s) =>
    poster(`contamination/${s.entite.id}/accepter`, "Décision enregistrée."),
  sallesDistinctes: (s) =>
    poster(`doublon/${s.entite.id}/distinctes`, "Décision enregistrée."),
  ignorerEcart: (s) =>
    poster(`intervention/${s.entite.id}/accepter`, "Nom publié accepté."),
  voirFiche: (s) => emit("voir-fiche", s.entite),
  ecarter: (s) => motif.value.ouvrir(s),
  annulerDecision: (s) =>
    poster(`${s.id}/annuler-decision`, "Décision annulée."),
};

// Un second clic avant la réponse enverrait la même décision deux fois.
async function agir(signalement, action, valeur) {
  if (decisionEnCours) return;
  decisionEnCours = true;
  try {
    await ACTIONS[action](signalement, valeur);
  } finally {
    decisionEnCours = false;
  }
}

onMounted(() => charger());
onUnmounted(() => {
  lecture?.abort();
  demontage.abort();
});
</script>

<style scoped>
.vues {
  display: flex;
  flex-wrap: wrap;
  gap: var(--espace-4);
  margin: var(--espace-6) 0;
}

.liste-signalements {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  gap: var(--espace-6);
}
</style>
