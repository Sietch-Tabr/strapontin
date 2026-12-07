<template>
  <section id="configuration" class="admin-section">
    <EtatChargement v-if="chargement" />
    <template v-else>
      <!-- Général -->
      <div class="param-bloc">
        <h3 class="param-libelle">Général</h3>
        <template
          v-for="cle in [
            'CONTACT_EMAIL',
            'ADMIN_ALERT_EMAIL',
            'PUBLIC_BASE_URL',
            'SIGNAL_LIEN',
          ]"
          :key="cle"
        >
          <div class="config-groupe-item">
            <div class="param-libelle-ligne">
              <span class="param-libelle">{{ cle }}</span>
              <span
                v-if="configParCle[cle]?.presente"
                class="badge badge-succes"
                >Configurée</span
              >
              <span v-else class="badge badge-manquant" role="status"
                >Non configurée</span
              >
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
        </template>
      </div>

      <!-- TM API -->
      <div class="param-bloc">
        <h3 class="param-libelle">TM API</h3>
        <template v-if="configParCle['TICKETMASTER_API_KEY']">
          <div class="param-libelle-ligne">
            <span class="param-libelle">TICKETMASTER_API_KEY</span>
            <span
              v-if="configParCle['TICKETMASTER_API_KEY'].presente"
              class="badge badge-succes"
              >Configurée</span
            >
            <span v-else class="badge badge-manquant" role="status"
              >Non configurée</span
            >
            <span v-if="etatTm === 'valide'" class="badge badge-succes"
              >Valide</span
            >
            <span v-else-if="etatTm === 'invalide'" class="badge badge-erreur"
              >Invalide</span
            >
          </div>
          <p class="param-aide">Clé d'API Ticketmaster Discovery v2.</p>
          <form
            class="form-inline"
            @submit.prevent="sauvegarderConfig('TICKETMASTER_API_KEY', $event)"
          >
            <input
              type="password"
              name="valeur"
              autocomplete="new-password"
              placeholder="Nouvelle valeur…"
              aria-label="Valeur de TICKETMASTER_API_KEY"
            />
            <button type="submit" class="bouton bouton-primaire">
              Enregistrer
            </button>
          </form>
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

      <!-- Configuration Resend -->
      <div class="param-bloc">
        <h3 class="param-libelle">Configuration Resend</h3>
        <template v-if="configParCle['RESEND_API_KEY']">
          <div class="param-libelle-ligne">
            <span class="param-libelle">RESEND_API_KEY</span>
            <span
              v-if="configParCle['RESEND_API_KEY'].presente"
              class="badge badge-succes"
              >Configurée</span
            >
            <span v-else class="badge badge-manquant" role="status"
              >Non configurée</span
            >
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
          <form
            class="form-inline"
            @submit.prevent="sauvegarderConfig('RESEND_API_KEY', $event)"
          >
            <input
              type="password"
              name="valeur"
              autocomplete="new-password"
              placeholder="Nouvelle valeur…"
              aria-label="Valeur de RESEND_API_KEY"
            />
            <button type="submit" class="bouton bouton-primaire">
              Enregistrer
            </button>
          </form>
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
        <template v-if="configParCle['RESEND_WEBHOOK_SECRET']">
          <div class="config-groupe-item">
            <div class="param-libelle-ligne">
              <span class="param-libelle">RESEND_WEBHOOK_SECRET</span>
              <span
                v-if="configParCle['RESEND_WEBHOOK_SECRET'].presente"
                class="badge badge-succes"
                >Configurée</span
              >
              <span v-else class="badge badge-manquant" role="status"
                >Non configurée</span
              >
            </div>
            <p class="param-aide">{{ descriptionWebhookSecret }}</p>
            <form
              class="form-inline"
              @submit.prevent="
                sauvegarderConfig('RESEND_WEBHOOK_SECRET', $event)
              "
            >
              <input
                type="password"
                name="valeur"
                autocomplete="new-password"
                placeholder="Nouvelle valeur…"
                aria-label="Valeur de RESEND_WEBHOOK_SECRET"
              />
              <button type="submit" class="bouton bouton-primaire">
                Enregistrer
              </button>
            </form>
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
        </template>
      </div>

      <!-- Webhooks Resend -->
      <div v-if="configParCle['RESEND_API_KEY']?.presente" class="param-bloc">
        <h3 class="param-libelle">Événements webhook Resend</h3>
        <p class="param-aide">
          Derniers événements reçus par l'endpoint Resend configuré — un
          événement en échec de livraison peut être rejoué manuellement.
        </p>
        <p
          v-if="!chargementWebhooks && !evenementsWebhook.length"
          class="etat-vide-texte"
        >
          Aucun événement récent (ou webhook Resend non configuré côté
          endpoint).
        </p>
        <EtatChargement v-if="chargementWebhooks" />
        <div
          v-else-if="evenementsWebhook.length"
          class="table-conteneur table-cartes"
        >
          <table id="table-webhooks-resend">
            <thead>
              <tr>
                <th>Type</th>
                <th>Statut</th>
                <th>Date</th>
                <th>Actions</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="e in evenementsWebhook" :key="e.id">
                <td data-label="Type">{{ e.type }}</td>
                <td data-label="Statut">{{ e.statut ?? "—" }}</td>
                <td data-label="Date">
                  {{ e.creeLe ? formaterInstant(e.creeLe) : "—" }}
                </td>
                <td data-label="Actions">
                  <button
                    v-if="e.statut === 'failed'"
                    type="button"
                    class="bouton bouton-secondaire bouton-petit"
                    :disabled="rejeuEnCours === e.id"
                    @click="rejouerEvenementWebhook(e.id)"
                  >
                    {{ rejeuEnCours === e.id ? "Rejeu…" : "Rejouer" }}
                  </button>
                  <button
                    type="button"
                    class="bouton bouton-secondaire bouton-petit"
                    @click="ouvrirTentatives(e.id)"
                  >
                    Tentatives
                  </button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>

      <!-- Liste de suppression Resend -->
      <div v-if="configParCle['RESEND_API_KEY']?.presente" class="param-bloc">
        <h3 class="param-libelle">Liste de suppression Resend</h3>
        <p class="param-aide">
          Adresses email bloquées définitivement par Resend (bounces, plaintes)
          — un envoi vers l'une d'elles échoue sans jamais être retenté tant
          qu'elle n'en est pas retirée.
        </p>
        <p
          v-if="!chargementSuppressions && !suppressions.length"
          class="etat-vide-texte"
        >
          Aucune adresse sur la liste de suppression.
        </p>
        <EtatChargement v-if="chargementSuppressions" />
        <div
          v-else-if="suppressions.length"
          class="table-conteneur table-cartes"
        >
          <table id="table-suppressions-resend">
            <thead>
              <tr>
                <th>Email</th>
                <th>Origine</th>
                <th>Date</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="s in suppressions" :key="s.id">
                <td data-label="Email">{{ s.email }}</td>
                <td data-label="Origine">{{ s.origine ?? "—" }}</td>
                <td data-label="Date">
                  {{ s.creeLe ? formaterInstant(s.creeLe) : "—" }}
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>

      <!-- VAPID -->
      <div class="param-bloc param-bloc-danger">
        <h3 class="param-libelle">VAPID</h3>
        <details class="config-vapid-details">
          <summary>Qu'est-ce que les clés VAPID ?</summary>
          <p class="param-aide">
            Les clés VAPID permettent d'authentifier le serveur auprès des
            services de notification push. Régénérer les clés invalide tous les
            abonnements existants : les utilisateurs concernés sont prévenus par
            email, avec le motif saisi, et devront se réabonner.
          </p>
        </details>
        <template
          v-for="cle in ['VAPID_PUBLIC_KEY', 'VAPID_PRIVATE_KEY']"
          :key="cle"
        >
          <div class="config-groupe-item">
            <div class="param-libelle-ligne">
              <span class="param-libelle">{{ cle }}</span>
              <span
                v-if="configParCle[cle]?.presente"
                class="badge badge-succes"
                >Configurée</span
              >
              <span v-else class="badge badge-manquant" role="status"
                >Non configurée</span
              >
            </div>
          </div>
        </template>
        <div class="config-groupe-item">
          <p class="param-aide config-vapid-avertissement">
            Régénérer les clés invalide tous les abonnements push existants.
          </p>
          <button
            type="button"
            class="bouton bouton-danger"
            @click="ouvrirDialogVapid"
          >
            Régénérer les clés VAPID (invalide tous les abonnements push)
          </button>
          <p
            v-if="resultatVapid"
            class="alerte"
            :class="
              resultatVapid.nbComptesNonPrevenus > 0
                ? 'alerte-avertissement'
                : 'alerte-succes'
            "
            role="status"
          >
            {{ resultatVapid.nbAppareils }} appareil{{
              resultatVapid.nbAppareils > 1
                ? "s ont été retirés"
                : " a été retiré"
            }}
            ; {{ resultatVapid.nbComptesPrevenus }} compte{{
              resultatVapid.nbComptesPrevenus > 1
                ? "s ont été prévenus"
                : " a été prévenu"
            }}
            par email<template v-if="resultatVapid.nbComptesNonPrevenus > 0"
              >, mais {{ resultatVapid.nbComptesNonPrevenus }} compte{{
                resultatVapid.nbComptesNonPrevenus > 1 ? "s n'ont" : " n'a"
              }}
              pas pu l'être (quota d'emails atteint ou envoi en échec) :
              consulter les logs admin pour les identifiants</template
            >.
          </p>
        </div>
      </div>

      <!-- APP_CONFIG_SECRET -->
      <div class="param-bloc">
        <h3 class="param-libelle">APP_CONFIG_SECRET</h3>
        <div class="param-libelle-ligne">
          <span
            v-if="appConfigSecretPresente"
            class="badge badge-succes"
            role="status"
            >Clé configurée</span
          >
          <span v-else class="badge badge-manquant" role="status"
            >Clé absente</span
          >
        </div>
        <p class="param-aide">
          Variable d'environnement de chiffrement de la configuration. Changer
          cette clé rend toutes les valeurs chiffrées illisibles.
        </p>
      </div>
    </template>
  </section>

  <dialog
    id="dialog-vapid"
    ref="dialogVapidRef"
    aria-labelledby="titre-dialog-vapid"
    aria-modal="true"
  >
    <h2 id="titre-dialog-vapid" class="dialog-titre">
      Régénérer les clés VAPID ?
    </h2>
    <p class="dialog-corps">
      Tous les abonnements push existants seront invalidés. Chaque utilisateur
      qui perd un appareil recevra un email avec le motif ci-dessous et devra se
      réabonner aux notifications.
    </p>
    <div class="form-champ">
      <label class="form-label" for="vapid-motif">Motif (obligatoire)</label>
      <input
        id="vapid-motif"
        v-model="motifVapid"
        type="text"
        class="form-control"
        maxlength="300"
        autocomplete="off"
        required
      />
    </div>
    <div class="dialog-pied">
      <button
        id="dialog-vapid-confirmer"
        type="button"
        class="bouton bouton-danger"
        :disabled="motifVapid.trim() === ''"
        @click="confirmerVapid"
      >
        Régénérer
      </button>
      <button
        id="dialog-vapid-annuler"
        type="button"
        class="bouton bouton-texte"
        @click="fermerDialogVapid"
      >
        Annuler
      </button>
    </div>
  </dialog>

  <dialog
    id="dialog-tentatives"
    ref="dialogTentativesRef"
    aria-labelledby="titre-dialog-tentatives"
    aria-modal="true"
  >
    <h2 id="titre-dialog-tentatives" class="dialog-titre">
      Tentatives de livraison
    </h2>
    <EtatChargement v-if="chargementTentatives" />
    <p v-else-if="!tentatives.length" class="etat-vide-texte">
      Aucune tentative trouvée.
    </p>
    <ul v-else class="tentatives-liste">
      <li v-for="t in tentatives" :key="t.id">
        <strong>{{ t.httpStatusCode ?? "—" }}</strong>
        — {{ t.envoyeeLe ? formaterInstant(t.envoyeeLe) : "—" }}
        <div v-if="t.reponse" class="tentatives-reponse texte-discret">
          {{ t.reponse }}
        </div>
      </li>
    </ul>
    <div class="dialog-pied">
      <button
        type="button"
        class="bouton bouton-secondaire"
        @click="dialogTentativesRef.close()"
      >
        Fermer
      </button>
    </div>
  </dialog>
</template>

<script setup>
import { appelApi, lireJson } from "../../utils/api.js";
defineOptions({ name: "AdminConfig" });

import { shallowRef, ref, computed, onMounted } from "vue";
import EtatChargement from "../EtatChargement.vue";
import { useDialog } from "../../composables/useDialog.js";
import { useToasts } from "../../composables/useToasts.js";
import { formaterInstant } from "../../composables/useDates.js";

const { afficherToast } = useToasts();
const {
  dialogRef: dialogVapidRef,
  ouvrir: ouvrirDialogVapidModal,
  fermer: fermerDialogVapidModal,
} = useDialog();
const { dialogRef: dialogTentativesRef, ouvrir: ouvrirDialogTentativesModal } =
  useDialog();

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
const motifVapid = ref("");
const resultatVapid = ref(null);
const configs = shallowRef([]);
const appConfigSecretPresente = ref(false);
const etatTm = ref(null);
const testTmEnCours = ref(false);
const etatEmail = ref(null);
const testEmailEnCours = ref(false);
const chargementWebhooks = ref(false);
const evenementsWebhook = shallowRef([]);
const rejeuEnCours = ref(null);
const rotationEnCours = ref(false);
const chargementTentatives = ref(false);
const tentatives = shallowRef([]);
const chargementSuppressions = ref(false);
const suppressions = shallowRef([]);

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

async function charger() {
  try {
    const [repConfig, repInfo] = await Promise.all([
      appelApi("/api/admin/config"),
      appelApi("/api/admin/info"),
    ]);
    if (repConfig.ok) configs.value = await lireJson(repConfig);
    if (repInfo.ok) {
      const info = await lireJson(repInfo);
      appConfigSecretPresente.value = info.appConfigSecretPresente ?? false;
    }
    if (configParCle.value["RESEND_API_KEY"]?.presente) {
      chargerWebhooks();
      chargerSuppressions();
    }
  } catch (_) {
    afficherToast("Impossible de charger la configuration.", "erreur");
  } finally {
    chargement.value = false;
  }
}

async function chargerWebhooks() {
  chargementWebhooks.value = true;
  try {
    const rep = await appelApi("/api/admin/webhooks/resend/evenements");
    if (rep.ok) {
      evenementsWebhook.value = await lireJson(rep);
    } else {
      afficherToast(
        "Impossible de charger les événements webhook.",
        "erreur",
      );
    }
  } catch (_) {
    afficherToast(
      "Impossible de charger les événements webhook. Vérifiez votre connexion et réessayez.",
      "erreur",
    );
  } finally {
    chargementWebhooks.value = false;
  }
}

async function rejouerEvenementWebhook(id) {
  rejeuEnCours.value = id;
  try {
    const rep = await appelApi(
      `/api/admin/webhooks/resend/evenements/${id}/rejouer`,
      { method: "POST" },
    );
    if (rep.ok) {
      afficherToast("Événement rejoué.", "succes");
    } else {
      const corps = await lireJson(rep);
      afficherToast(corps.erreur || "Rejeu impossible.", "erreur");
    }
  } catch (_) {
    afficherToast("Impossible de rejouer l'événement. Vérifiez votre connexion et réessayez.", "erreur");
  } finally {
    rejeuEnCours.value = null;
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
    afficherToast("Impossible de renouveler le secret de signature. Vérifiez votre connexion et réessayez.", "erreur");
  } finally {
    rotationEnCours.value = false;
  }
}

async function ouvrirTentatives(eventId) {
  tentatives.value = [];
  chargementTentatives.value = true;
  ouvrirDialogTentativesModal();
  try {
    const rep = await appelApi(
      `/api/admin/webhooks/resend/evenements/${eventId}/tentatives`,
    );
    if (rep.ok) {
      tentatives.value = await lireJson(rep);
    } else {
      afficherToast("Impossible de charger les tentatives.", "erreur");
    }
  } catch (_) {
    afficherToast("Impossible de charger les tentatives. Vérifiez votre connexion et réessayez.", "erreur");
  } finally {
    chargementTentatives.value = false;
  }
}

async function chargerSuppressions() {
  chargementSuppressions.value = true;
  try {
    const rep = await appelApi("/api/admin/webhooks/resend/suppressions");
    if (rep.ok) {
      suppressions.value = await lireJson(rep);
    } else {
      afficherToast("Impossible de charger les suppressions.", "erreur");
    }
  } catch (_) {
    afficherToast(
      "Impossible de charger les suppressions. Vérifiez votre connexion et réessayez.",
      "erreur",
    );
  } finally {
    chargementSuppressions.value = false;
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
    afficherToast("Impossible de tester la clé Ticketmaster. Vérifiez votre connexion et réessayez.", "erreur");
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
    afficherToast("Impossible d'envoyer l'email de test. Vérifiez votre connexion et réessayez.", "erreur");
  } finally {
    testEmailEnCours.value = false;
  }
}

async function sauvegarderConfig(cle, event) {
  const valeur = event.target.querySelector("[name=valeur]")?.value ?? "";
  try {
    const rep = await appelApi("/api/admin/config", {
      method: "PATCH",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ cle, valeur }),
    });
    const corps = await lireJson(rep);
    if (rep.ok) {
      afficherToast("Configuration sauvegardée.", "succes");
      if (cle === "TICKETMASTER_API_KEY") etatTm.value = null;
      if (cle === "RESEND_API_KEY") etatEmail.value = null;
      const repConfig = await appelApi("/api/admin/config");
      if (repConfig.ok) configs.value = await lireJson(repConfig);
    } else {
      afficherToast(corps.erreur || "Impossible d'enregistrer la configuration.", "erreur");
    }
  } catch {
    afficherToast("Impossible d'enregistrer la configuration. Vérifiez votre connexion et réessayez.", "erreur");
  }
}

function ouvrirDialogVapid() {
  motifVapid.value = "";
  ouvrirDialogVapidModal();
}

function fermerDialogVapid() {
  fermerDialogVapidModal();
}

async function confirmerVapid() {
  const motif = motifVapid.value.trim();
  if (motif === "") return;
  fermerDialogVapid();
  try {
    const rep = await appelApi("/api/admin/vapid/generer", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ motif }),
    });
    const corps = await lireJson(rep);
    if (rep.ok) {
      const nb = corps.nbAbonnementsSupprimes ?? 0;
      resultatVapid.value = {
        nbAppareils: nb,
        nbComptesPrevenus: corps.nbComptesPrevenus ?? 0,
        nbComptesNonPrevenus: corps.nbComptesNonPrevenus ?? 0,
      };
      afficherToast(
        `Clés des notifications push régénérées : ${nb} appareil${nb !== 1 ? "s devront" : " devra"} réactiver les notifications push.`,
        "succes",
      );
      const repConfig = await appelApi("/api/admin/config");
      if (repConfig.ok) configs.value = await lireJson(repConfig);
    } else {
      afficherToast(corps.erreur || "Impossible de générer les clés.", "erreur");
    }
  } catch {
    afficherToast("Impossible de générer les clés. Vérifiez votre connexion et réessayez.", "erreur");
  }
}

onMounted(charger);
</script>

<style scoped>
.tentatives-liste {
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: var(--espace-4);
  font-size: var(--texte-m);
}

.tentatives-reponse {
  font-family: monospace;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.config-groupe-item {
  border-top: 1px solid var(--border);
  margin-top: var(--espace-6);
  padding-top: var(--espace-6);
}

.config-vapid-details {
  margin-bottom: var(--espace-4);
}

.config-vapid-details summary {
  font-size: var(--texte-xs);
  color: var(--fg-muted);
  cursor: pointer;
  user-select: none;
}

.config-vapid-details[open] summary {
  margin-bottom: var(--espace-2);
}

.config-vapid-avertissement {
  font-weight: 500;
  color: var(--danger);
}

.param-libelle-ligne {
  display: flex;
  align-items: center;
  gap: var(--espace-4);
  margin-bottom: var(--espace-2);
}

.param-libelle-ligne .param-libelle {
  margin-bottom: 0;
}
</style>
