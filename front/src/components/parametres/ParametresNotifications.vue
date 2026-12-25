<template>
  <section id="notifications" class="parametres-section">
    <h2 class="lecteur-ecran">Notifications</h2>

    <EtatChargement v-if="chargement" />
    <EchecChargement
      v-else-if="echec"
      message="Impossible de charger les notifications."
      @reessayer="charger"
    />
    <template v-else>
      <form class="form-vertical" @submit.prevent="sauvegarderNotifications">
        <div class="param-bloc">
          <h3 id="notif-frequence-titre" class="param-libelle">Fréquence</h3>
          <p class="param-aide">
            Elle s'applique à l'email comme au push. {{ PLAGE_SILENCIEUSE }}
          </p>
          <div
            class="form-checkboxes"
            role="radiogroup"
            aria-labelledby="notif-frequence-titre"
          >
            <label
              v-for="option in FREQUENCES"
              :key="option.valeur"
              class="notif-radio"
            >
              <input v-model="frequence" type="radio" :value="option.valeur" />
              <span>{{ option.libelle }}</span>
            </label>
          </div>
        </div>

        <div class="param-bloc">
          <h3 class="param-libelle">Email</h3>
          <div class="form-checkboxes">
            <label>
              <input
                v-model="canalEmail"
                type="checkbox"
                :disabled="!resendDisponible"
              />
              <span>Recevoir les notifications par email</span>
            </label>
          </div>
          <p v-if="!resendDisponible" class="param-aide">
            Les emails ne sont pas disponibles pour le moment.
          </p>
          <div class="form-checkboxes notif-contenus">
            <label>
              <input
                v-model="notifArtistes"
                type="checkbox"
                :disabled="!canalEmail"
              />
              <span>Concerts des artistes suivis</span>
            </label>
            <label>
              <input
                v-model="notifSalles"
                type="checkbox"
                :disabled="!canalEmail"
              />
              <span>Concerts des salles suivies</span>
            </label>
          </div>
        </div>

        <div v-if="push.pushSupporte" class="param-bloc">
          <h3 class="param-libelle">Push</h3>
          <p v-if="!push.vapidDisponible" class="param-aide">
            Les notifications push ne sont pas configurées (clé VAPID manquante
            dans la configuration admin).
          </p>
          <p v-else-if="push.pushPermission === 'denied'" class="param-aide">
            Les notifications sont bloquées dans votre navigateur. Pour les
            activer, modifiez les permissions du site dans les paramètres de
            votre navigateur.
          </p>
          <template v-else>
            <div class="form-checkboxes">
              <label>
                <input
                  type="checkbox"
                  :checked="canalPush"
                  :disabled="push.pushEnCours"
                  @change="basculerPush($event)"
                />
                <span>Recevoir les notifications push</span>
              </label>
            </div>
            <p v-if="push.nbAppareilsAbonnes === 0" class="param-aide">
              Aucun appareil n'est abonné : en cochant, vous activez les
              notifications sur cet appareil.
            </p>
            <div class="form-checkboxes notif-contenus">
              <label>
                <input
                  v-model="notifArtistesPush"
                  type="checkbox"
                  :disabled="!canalPush"
                />
                <span>Concerts des artistes suivis</span>
              </label>
              <label>
                <input
                  v-model="notifSallesPush"
                  type="checkbox"
                  :disabled="!canalPush"
                />
                <span>Concerts des salles suivies</span>
              </label>
            </div>
            <p v-if="push.messagePush" class="alerte alerte-info" role="status">
              {{ push.messagePush }}
            </p>
          </template>
        </div>

        <div class="param-bloc">
          <h3 class="param-libelle">Nouvelle version</h3>
          <div class="form-checkboxes">
            <label>
              <input
                v-model="notifNouvelleVersion"
                type="checkbox"
                :disabled="frequence === 'jamais'"
                aria-describedby="aide-nouvelle-version"
              />
              <span>Être prévenu d'une nouvelle version de l'application</span>
            </label>
          </div>
          <p id="aide-nouvelle-version" class="param-aide">
            Par push sur vos appareils abonnés ; sans appareil push, par email.
            Une seule annonce par version.
          </p>
        </div>

        <div class="notif-enregistrement">
          <button type="submit" class="bouton bouton-primaire">
            Enregistrer
          </button>
          <p v-if="modifie" class="alerte alerte-avertissement" role="status">
            Modifications non enregistrées.
          </p>
          <p v-else class="param-aide">
            Enregistre la fréquence, l'email et le push. Les appareils
            ci-dessous s'appliquent aussitôt.
          </p>
        </div>
      </form>

      <AppareilsPush
        v-if="push.pushSupporte && push.vapidDisponible"
        :abonnements="push.abonnements"
        :endpoint-navigateur="push.endpointNavigateur"
        :push-abonne="push.pushAbonne"
        :push-non-enregistre="push.pushNonEnregistre"
        :push-permission="push.pushPermission"
        :push-en-cours="push.pushEnCours"
        :test-en-cours="push.testEnCours"
        @revoquer="push.revoquerAppareil"
        @activer="activerSurCetAppareil"
        @tester="push.testerPush"
      />
    </template>
    <DialogueConfirmation ref="dialogueConfirmation" />
  </section>
</template>

<script setup>
import EchecChargement from "../EchecChargement.vue";
import { appelApi, lireJson } from "../../utils/api.js";
defineOptions({ name: "ParametresNotifications" });

import { ref, reactive, computed, watch, onMounted, onUnmounted } from "vue";
import { useToasts } from "../../composables/useToasts.js";
import DialogueConfirmation from "../DialogueConfirmation.vue";
import EtatChargement from "../EtatChargement.vue";
import AppareilsPush from "./AppareilsPush.vue";
import { FREQUENCES, PLAGE_SILENCIEUSE } from "../../utils/notifications.js";
import { lireVapid } from "../../composables/useAbonnementPush.js";
import { useAppareilsPush } from "../../composables/useAppareilsPush.js";

const { afficherToast } = useToasts();

const dialogueConfirmation = ref(null);
const chargement = ref(true);
const resendDisponible = ref(false);
const frequence = ref("jamais");
const notifArtistes = ref(false);
const notifSalles = ref(false);
const notifArtistesPush = ref(false);
const notifSallesPush = ref(false);
const notifNouvelleVersion = ref(false);
// Dernières préférences enregistrées : la révocation du dernier appareil retire le push sans
// enregistrer les autres modifications en cours dans le formulaire.
let enregistrees = null;

// Un canal est actif dès qu'un de ses contenus est coché : « Jamais » ne sert aucun canal.
const canalEmail = computed({
  get: () => notifArtistes.value || notifSalles.value,
  set: (actif) => {
    notifArtistes.value = actif;
    notifSalles.value = actif;
    if (actif && frequence.value === "jamais") frequence.value = "hebdomadaire";
  },
});
const canalPush = computed(
  () => notifArtistesPush.value || notifSallesPush.value,
);

watch(frequence, (valeur) => {
  if (valeur === "jamais") {
    notifArtistes.value = false;
    notifSalles.value = false;
    notifArtistesPush.value = false;
    notifSallesPush.value = false;
    notifNouvelleVersion.value = false;
  }
});

const controleur = new AbortController();
const push = reactive(
  useAppareilsPush({
    signal: controleur.signal,
    apresRetrait: () => retirerPushSiAucunAppareil(),
  }),
);

// Écart entre le formulaire et les dernières préférences enregistrées.
const modifie = computed(
  () =>
    enregistrees !== null &&
    JSON.stringify(instantane()) !== JSON.stringify(enregistrees),
);

function instantane() {
  return {
    frequenceNotifications: frequence.value,
    notifArtistes: notifArtistes.value,
    notifSalles: notifSalles.value,
    notifArtistesPush: notifArtistesPush.value,
    notifSallesPush: notifSallesPush.value,
    notifNouvelleVersion: notifNouvelleVersion.value,
  };
}

const echec = ref(false);

async function charger() {
  chargement.value = true;
  echec.value = false;
  try {
    const [repConfig, vapid] = await Promise.all([
      appelApi("/api/user/config", { signal: controleur.signal }),
      lireVapid(controleur.signal),
      push.chargerAbonnements(),
    ]);
    if (!repConfig.ok) throw new Error();
    {
      const config = await lireJson(repConfig);
      resendDisponible.value = config.resendDisponible ?? false;
      frequence.value = config.frequenceNotifications ?? "jamais";
      notifArtistes.value = config.notifArtistes ?? false;
      notifSalles.value = config.notifSalles ?? false;
      notifArtistesPush.value = config.notifArtistesPush ?? false;
      notifSallesPush.value = config.notifSallesPush ?? false;
      notifNouvelleVersion.value = config.notifNouvelleVersion ?? false;
      enregistrees = instantane();
    }
    await push.initialiserPush(vapid);
  } catch (e) {
    if (e.name !== "AbortError") {
      echec.value = true;
    }
  } finally {
    chargement.value = false;
  }
}

async function enregistrer(corps) {
  const rep = await appelApi("/api/user/config/notifications", {
    method: "PATCH",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(corps),
    signal: controleur.signal,
  });
  if (rep.ok) enregistrees = { ...corps };
  return rep;
}

// Vrai si les préférences sont enregistrées.
async function sauvegarderNotifications() {
  try {
    const rep = await enregistrer(instantane());
    if (rep.ok) {
      afficherToast("Préférences de notification enregistrées.", "succes");
      return true;
    }
    const corps = await lireJson(rep);
    afficherToast(
      corps.erreur || "Impossible d'enregistrer vos notifications.",
      "erreur",
    );
  } catch (e) {
    if (e.name === "AbortError") return false;
    afficherToast(
      "Impossible d'enregistrer vos notifications. Vérifiez votre connexion et réessayez.",
      "erreur",
    );
  }
  return false;
}

// Quitter la page avec des modifications : enregistrer, abandonner ou rester.
async function confirmerDepart() {
  const choix = await dialogueConfirmation.value?.choisir({
    titre: "Modifications non enregistrées",
    message:
      "Vos préférences de notification ont changé sans être enregistrées.",
    action: "Enregistrer",
    secondaire: "Abandonner les modifications",
    annuler: "Rester sur la page",
  });
  if (choix === "action") return await sauvegarderNotifications();
  return choix === "secondaire";
}

defineExpose({ modifie, confirmerDepart });

// Fermeture de l'onglet ou rechargement : le navigateur demande lui-même confirmation.
function avertirAvantFermeture(evenement) {
  if (modifie.value) evenement.preventDefault();
}

function retirerPushDuFormulaire() {
  notifArtistesPush.value = false;
  notifSallesPush.value = false;
  notifNouvelleVersion.value = false;
}

// Cocher le canal sans appareil abonné propose l'abonnement de cet appareil, et la case ne
// reste cochée qu'une fois l'abonnement réussi ; décocher propose de révoquer cet appareil.
async function basculerPush(evenement) {
  const coche = evenement.target.checked;
  push.messagePush = "";
  if (coche) {
    const abouti = await activerPush();
    if (!abouti) evenement.target.checked = false;
    return;
  }
  retirerPushDuFormulaire();
  if (push.pushAbonne) {
    const confirme = await dialogueConfirmation.value?.demander({
      titre: "Révoquer aussi cet appareil ?",
      message:
        "Les notifications push sont décochées. Révoquer cet appareil le désabonne aussi ; sinon il reste abonné sans rien recevoir.",
      action: "Révoquer cet appareil",
      danger: true,
    });
    if (confirme) await push.desabonnerCetAppareil();
  } else if (push.nbAppareilsAbonnes > 0) {
    push.messagePush =
      "D'autres appareils restent abonnés : révoquez-les dans la liste ci-dessous pour les désabonner.";
  }
}

async function activerPush() {
  if (frequence.value === "jamais") frequence.value = "hebdomadaire";
  if (push.nbAppareilsAbonnes === 0) {
    const abonne = await push.abonnerPush();
    if (!abonne) return false;
  }
  notifArtistesPush.value = true;
  notifSallesPush.value = true;
  return true;
}

async function activerSurCetAppareil() {
  const abonne = await push.abonnerPush();
  if (abonne && !canalPush.value) {
    afficherToast(
      "Cet appareil est abonné. Cochez « Recevoir les notifications push » pour choisir les contenus.",
      "succes",
    );
  }
}

// Sans appareil, les cases push n'ont plus d'effet : elles sont décochées et enregistrées.
async function retirerPushSiAucunAppareil() {
  if (push.nbAppareilsAbonnes > 0 || !enregistrees) return;
  const avait =
    enregistrees.notifArtistesPush ||
    enregistrees.notifSallesPush ||
    enregistrees.notifNouvelleVersion;
  retirerPushDuFormulaire();
  if (!avait) return;
  const rep = await enregistrer({
    ...enregistrees,
    notifArtistesPush: false,
    notifSallesPush: false,
    notifNouvelleVersion: false,
  });
  if (rep.ok) {
    push.messagePush =
      "Plus aucun appareil n'est abonné : les notifications push ont été désactivées.";
  }
}

onMounted(() => {
  window.addEventListener("beforeunload", avertirAvantFermeture);
  charger();
});
onUnmounted(() => {
  window.removeEventListener("beforeunload", avertirAvantFermeture);
  controleur.abort();
});
</script>

<style scoped>
.notif-contenus {
  margin-top: var(--espace-6);
  margin-left: var(--espace-12);
}

.notif-enregistrement {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--espace-8);
  margin-bottom: var(--espace-8);
}

.notif-enregistrement p {
  margin: 0;
}

.notif-radio {
  display: flex;
  align-items: center;
  gap: var(--espace-4);
  font-weight: normal;
  cursor: pointer;
}

.notif-radio input[type="radio"] {
  appearance: none;
  width: 1.125rem;
  height: 1.125rem;
  min-width: 1.125rem;
  border: 1.5px solid var(--border);
  border-radius: 50%;
  background: var(--bg);
  cursor: pointer;
  transition:
    background 0.15s,
    border-color 0.15s;
  position: relative;
}

.notif-radio input[type="radio"]:checked {
  border-color: var(--primary);
  background: var(--primary);
  box-shadow: inset 0 0 0 3px var(--bg);
}

.notif-radio input[type="radio"]:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.notif-radio:has(input:disabled) {
  cursor: not-allowed;
}
</style>
