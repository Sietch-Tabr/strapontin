<template>
  <div class="param-bloc">
    <h3 class="param-libelle">Événements webhook Resend</h3>
    <p class="param-aide">
      Derniers événements reçus par l'endpoint Resend configuré — un événement
      en échec de livraison peut être rejoué manuellement.
    </p>
    <p
      v-if="!chargementWebhooks && !evenementsWebhook.length"
      class="etat-vide-texte"
    >
      Aucun événement récent (ou webhook Resend non configuré côté endpoint).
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

  <div class="param-bloc">
    <h3 class="param-libelle">Liste de suppression Resend</h3>
    <p class="param-aide">
      Adresses email bloquées définitivement par Resend (bounces, plaintes) — un
      envoi vers l'une d'elles échoue sans jamais être retenté tant qu'elle n'en
      est pas retirée.
    </p>
    <p
      v-if="!chargementSuppressions && !suppressions.length"
      class="etat-vide-texte"
    >
      Aucune adresse sur la liste de suppression.
    </p>
    <EtatChargement v-if="chargementSuppressions" />
    <div v-else-if="suppressions.length" class="table-conteneur table-cartes">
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
        @click="fermerDialogTentatives"
      >
        Fermer
      </button>
    </div>
  </dialog>
</template>

<script setup>
import { shallowRef, ref, onMounted } from "vue";
import EtatChargement from "../EtatChargement.vue";
import { appelApi, lireJson } from "../../utils/api.js";
import { useDialog } from "../../composables/useDialog.js";
import { useToasts } from "../../composables/useToasts.js";
import { formaterInstant } from "../../composables/useDates.js";
defineOptions({ name: "AdminConfigWebhooksResend" });

// Événements webhook et liste de suppression de Resend : monté seulement quand la clé d'API
// Resend est présente, chaque liste se charge d'elle-même.
const { afficherToast } = useToasts();
const {
  dialogRef: dialogTentativesRef,
  ouvrir: ouvrirDialogTentativesModal,
  fermer: fermerDialogTentatives,
} = useDialog();

const chargementWebhooks = ref(false);
const evenementsWebhook = shallowRef([]);
const rejeuEnCours = ref(null);
const chargementTentatives = ref(false);
const tentatives = shallowRef([]);
const chargementSuppressions = ref(false);
const suppressions = shallowRef([]);

async function chargerWebhooks() {
  chargementWebhooks.value = true;
  try {
    const rep = await appelApi("/api/admin/webhooks/resend/evenements");
    if (rep.ok) {
      evenementsWebhook.value = await lireJson(rep);
    } else {
      afficherToast("Impossible de charger les événements webhook.", "erreur");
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

async function rejouerEvenementWebhook(id) {
  rejeuEnCours.value = id;
  try {
    const rep = await appelApi(
      `/api/admin/webhooks/resend/evenements/${id}/rejouer`,
      { method: "POST" },
    );
    if (rep.ok) {
      afficherToast("Événement rejoué.", "succes");
      await chargerWebhooks();
    } else {
      const corps = await lireJson(rep);
      afficherToast(corps.erreur || "Rejeu impossible.", "erreur");
    }
  } catch (_) {
    afficherToast(
      "Impossible de rejouer l'événement. Vérifiez votre connexion et réessayez.",
      "erreur",
    );
  } finally {
    rejeuEnCours.value = null;
  }
}

// Les tentatives d'un événement refermé ne s'affichent pas sous le suivant.
let evenementOuvert = null;

async function ouvrirTentatives(eventId) {
  evenementOuvert = eventId;
  tentatives.value = [];
  chargementTentatives.value = true;
  ouvrirDialogTentativesModal();
  try {
    const rep = await appelApi(
      `/api/admin/webhooks/resend/evenements/${eventId}/tentatives`,
    );
    if (rep.ok) {
      const lues = await lireJson(rep);
      if (evenementOuvert !== eventId) return;
      tentatives.value = lues;
    } else {
      afficherToast("Impossible de charger les tentatives.", "erreur");
    }
  } catch (_) {
    afficherToast(
      "Impossible de charger les tentatives. Vérifiez votre connexion et réessayez.",
      "erreur",
    );
  } finally {
    if (evenementOuvert === eventId) chargementTentatives.value = false;
  }
}

onMounted(() => {
  chargerWebhooks();
  chargerSuppressions();
});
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
</style>
