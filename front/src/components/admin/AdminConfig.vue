<template>
  <section id="configuration" class="admin-section">
    <EtatChargement v-if="chargement" />
    <EchecChargement
      v-else-if="echec"
      message="Impossible de charger la configuration."
      @reessayer="charger"
    />
    <template v-else>
      <div class="param-bloc">
        <h3 class="param-libelle">Général</h3>
        <div
          v-for="cle in [
            'CONTACT_EMAIL',
            'ADMIN_ALERT_EMAIL',
            'PUBLIC_BASE_URL',
            'SIGNAL_LIEN',
          ]"
          :key="cle"
          class="config-groupe-item"
        >
          <div class="param-libelle-ligne">
            <span class="param-libelle">{{ cle }}</span>
            <BadgeConfiguration
              :presente="configParCle[cle]?.presente ?? false"
            />
          </div>
          <p class="param-aide">{{ DESCRIPTIONS_CONFIG[cle] }}</p>
          <p v-if="configParCle[cle]?.valeur" class="param-aide">
            {{ configParCle[cle].valeur }}
          </p>
          <form
            class="form-inline"
            @submit.prevent="sauvegarderConfig(cle, $event)"
          >
            <input
              type="text"
              name="valeur"
              :value="configParCle[cle]?.valeur ?? ''"
              autocomplete="off"
              :aria-label="'Valeur de ' + cle"
            />
            <button type="submit" class="bouton bouton-primaire">
              Enregistrer
            </button>
          </form>
        </div>
      </div>

      <div class="param-bloc">
        <h3 class="param-libelle">TM API</h3>
        <template v-if="configParCle['TICKETMASTER_API_KEY']">
          <div class="param-libelle-ligne">
            <span class="param-libelle">TICKETMASTER_API_KEY</span>
            <BadgeConfiguration
              :presente="configParCle['TICKETMASTER_API_KEY'].presente"
            />
            <span v-if="etatTm === 'valide'" class="badge badge-succes"
              >Valide</span
            >
            <span v-else-if="etatTm === 'invalide'" class="badge badge-erreur"
              >Invalide</span
            >
          </div>
          <p class="param-aide">Clé d'API Ticketmaster Discovery v2.</p>
          <FormulaireSecret
            cle="TICKETMASTER_API_KEY"
            @sauvegarder="sauvegarderConfig"
          />
          <button
            v-if="configParCle['TICKETMASTER_API_KEY'].presente"
            type="button"
            class="bouton bouton-secondaire"
            :disabled="testTmEnCours"
            @click="testerTm"
          >
            {{ testTmEnCours ? "Test en cours…" : "Tester la clé" }}
          </button>
        </template>
      </div>

      <div class="param-bloc">
        <h3 class="param-libelle">Configuration Resend</h3>
        <template v-if="configParCle['RESEND_API_KEY']">
          <div class="param-libelle-ligne">
            <span class="param-libelle">RESEND_API_KEY</span>
            <BadgeConfiguration
              :presente="configParCle['RESEND_API_KEY'].presente"
            />
            <span v-if="etatEmail === 'envoye'" class="badge badge-succes"
              >Email envoyé</span
            >
            <span v-else-if="etatEmail === 'erreur'" class="badge badge-erreur"
              >Échec</span
            >
          </div>
          <p class="param-aide">
            Clé d'API Resend pour les notifications email.
          </p>
          <FormulaireSecret
            cle="RESEND_API_KEY"
            @sauvegarder="sauvegarderConfig"
          />
          <button
            v-if="configParCle['RESEND_API_KEY'].presente"
            type="button"
            class="bouton bouton-secondaire"
            :disabled="testEmailEnCours"
            @click="testerEmail"
          >
            {{
              testEmailEnCours ? "Envoi en cours…" : "Envoyer un email de test"
            }}
          </button>
        </template>
        <div
          v-if="configParCle['RESEND_WEBHOOK_SECRET']"
          class="config-groupe-item"
        >
          <div class="param-libelle-ligne">
            <span class="param-libelle">RESEND_WEBHOOK_SECRET</span>
            <BadgeConfiguration
              :presente="configParCle['RESEND_WEBHOOK_SECRET'].presente"
            />
          </div>
          <p class="param-aide">{{ descriptionWebhookSecret }}</p>
          <FormulaireSecret
            cle="RESEND_WEBHOOK_SECRET"
            @sauvegarder="sauvegarderConfig"
          />
          <button
            type="button"
            class="bouton bouton-texte"
            :disabled="rotationEnCours"
            @click="rotationSecretWebhook"
          >
            {{
              rotationEnCours
                ? "Rotation…"
                : "Renouveler sans passer par le dashboard Resend"
            }}
          </button>
        </div>
      </div>

      <AdminConfigWebhooksResend
        v-if="configParCle['RESEND_API_KEY']?.presente"
        :key="generation"
      />
      <AdminConfigSecuriteResend
        v-if="configParCle['RESEND_API_KEY']?.presente"
        :key="'securite-' + generation"
      />

      <AdminConfigVapid
        :config-par-cle="configParCle"
        @regenere="rechargerConfigs"
      />

      <div class="param-bloc">
        <h3 class="param-libelle">APP_CONFIG_SECRET</h3>
        <div class="param-libelle-ligne">
          <BadgeConfiguration
            :presente="appConfigSecretPresente"
            libelle="Clé configurée"
            libelle-absente="Clé absente"
          />
        </div>
        <p class="param-aide">
          Variable d'environnement de chiffrement de la configuration. Changer
          cette clé rend toutes les valeurs chiffrées illisibles.
        </p>
      </div>
    </template>
    <DialogueIdentiteAdmin ref="identiteRef" :totp-actif="totpActif" />
  </section>
</template>

<script setup>
import EchecChargement from "../EchecChargement.vue";
import { appelApi, lireJson } from "../../utils/api.js";
defineOptions({ name: "AdminConfig" });

import { shallowRef, ref, computed, onMounted } from "vue";
import EtatChargement from "../EtatChargement.vue";
import BadgeConfiguration from "./BadgeConfiguration.vue";
import FormulaireSecret from "./FormulaireSecret.vue";
import DialogueIdentiteAdmin from "./DialogueIdentiteAdmin.vue";
import AdminConfigVapid from "./AdminConfigVapid.vue";
import AdminConfigSecuriteResend from "./AdminConfigSecuriteResend.vue";
import AdminConfigWebhooksResend from "./AdminConfigWebhooksResend.vue";
import { useToasts } from "../../composables/useToasts.js";

const { afficherToast } = useToasts();

const DESCRIPTIONS_CONFIG = {
  CONTACT_EMAIL:
    "Adresse d'expédition des emails (From: et Reply-To:). Doit appartenir à un domaine vérifié dans Resend.",
  ADMIN_ALERT_EMAIL:
    "Adresse recevant les alertes système (bounce, plainte spam, worker inactif, logs erreur). Doit être différente de CONTACT_EMAIL et posséder une vraie boîte de réception. Si absente, repli automatique sur l'email du premier administrateur.",
  PUBLIC_BASE_URL:
    "URL publique de l'application (ex. https://strapontin.kwaite.fr).",
  SIGNAL_LIEN:
    "Lien Signal optionnel (groupe ou contact). Si renseigné, affiché sur la page Aide.",
};

const chargement = ref(true);
// Incrémenté à chaque rechargement complet pour relire les listes Resend.
const generation = ref(0);
const configs = shallowRef([]);
const appConfigSecretPresente = ref(false);
const etatTm = ref(null);
const testTmEnCours = ref(false);
const etatEmail = ref(null);
const testEmailEnCours = ref(false);
const rotationEnCours = ref(false);
const totpActif = ref(false);
const identiteRef = ref(null);

// Ces clés détournent les liens de réinitialisation : le serveur exige une preuve.
const CLES_PROTEGEES = [
  "PUBLIC_BASE_URL",
  "RESEND_API_KEY",
  "RESEND_WEBHOOK_SECRET",
];

const configParCle = computed(() => {
  const map = {};
  for (const c of configs.value) map[c.cle] = c;
  return map;
});

const descriptionWebhookSecret = computed(() => {
  const baseUrl =
    configParCle.value["PUBLIC_BASE_URL"]?.valeur ?? "PUBLIC_BASE_URL";
  return (
    "Clé de signature des webhooks Resend (détection des bounces email)." +
    " À récupérer dans le dashboard Resend → Webhooks → créer un endpoint" +
    " avec l'URL " +
    baseUrl +
    "/api/webhooks/resend" +
    " (événements : email.bounced, email.complained)."
  );
});

const echec = ref(false);

async function rechargerConfigs() {
  const rep = await appelApi("/api/admin/config");
  if (rep.ok) configs.value = await lireJson(rep);
}

async function charger() {
  try {
    const [repConfig, repInfo, repProfil] = await Promise.all([
      appelApi("/api/admin/config"),
      appelApi("/api/admin/info"),
      appelApi("/api/user/profile"),
    ]);
    if (repProfil.ok) {
      totpActif.value = (await lireJson(repProfil)).twoFactorActif === true;
    }
    if (!repConfig.ok) throw new Error();
    configs.value = await lireJson(repConfig);
    echec.value = false;
    if (repInfo.ok) {
      const info = await lireJson(repInfo);
      appConfigSecretPresente.value = info.appConfigSecretPresente ?? false;
    }
    generation.value++;
  } catch (_) {
    echec.value = true;
  } finally {
    chargement.value = false;
  }
}

async function rotationSecretWebhook() {
  rotationEnCours.value = true;
  try {
    const rep = await appelApi("/api/admin/webhooks/resend/rotation-secret", {
      method: "POST",
    });
    if (rep.ok) {
      afficherToast("Secret de signature renouvelé.", "succes");
      await charger();
    } else {
      const corps = await lireJson(rep);
      afficherToast(corps.erreur || "Rotation impossible.", "erreur");
    }
  } catch (_) {
    afficherToast(
      "Impossible de renouveler le secret de signature. Vérifiez votre connexion et réessayez.",
      "erreur",
    );
  } finally {
    rotationEnCours.value = false;
  }
}

async function testerTm() {
  testTmEnCours.value = true;
  etatTm.value = null;
  try {
    const rep = await appelApi("/api/admin/config/tester-tm", {
      method: "POST",
    });
    etatTm.value = rep.ok ? "valide" : "invalide";
    if (!rep.ok) afficherToast("Clé Ticketmaster invalide.", "erreur");
  } catch (_) {
    etatTm.value = "invalide";
    afficherToast(
      "Impossible de tester la clé Ticketmaster. Vérifiez votre connexion et réessayez.",
      "erreur",
    );
  } finally {
    testTmEnCours.value = false;
  }
}

async function testerEmail() {
  testEmailEnCours.value = true;
  etatEmail.value = null;
  try {
    const rep = await appelApi("/api/admin/config/tester-email", {
      method: "POST",
    });
    if (rep.ok) {
      etatEmail.value = "envoye";
      afficherToast("Email de test envoyé.", "succes");
    } else {
      etatEmail.value = "erreur";
      const corps = await lireJson(rep);
      afficherToast(corps.erreur || "Envoi impossible.", "erreur");
    }
  } catch (_) {
    etatEmail.value = "erreur";
    afficherToast(
      "Impossible d'envoyer l'email de test. Vérifiez votre connexion et réessayez.",
      "erreur",
    );
  } finally {
    testEmailEnCours.value = false;
  }
}

async function sauvegarderConfig(cle, event) {
  const formulaire = event.target;
  const valeur = event.target.querySelector("[name=valeur]")?.value ?? "";
  let preuve = {};
  if (CLES_PROTEGEES.includes(cle)) {
    preuve = await identiteRef.value.demander();
    if (!preuve) return;
  }
  try {
    const rep = await appelApi("/api/admin/config", {
      method: "PATCH",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ cle, valeur, ...preuve }),
    });
    const corps = await lireJson(rep);
    if (rep.ok) {
      afficherToast("Configuration sauvegardée.", "succes");
      formulaire.reset();
      if (cle === "TICKETMASTER_API_KEY") etatTm.value = null;
      if (cle === "RESEND_API_KEY") etatEmail.value = null;
      await rechargerConfigs();
    } else {
      afficherToast(
        corps.erreur || "Impossible d'enregistrer la configuration.",
        "erreur",
      );
    }
  } catch {
    afficherToast(
      "Impossible d'enregistrer la configuration. Vérifiez votre connexion et réessayez.",
      "erreur",
    );
  }
}

onMounted(charger);
</script>
