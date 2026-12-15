<template>
  <div class="param-bloc param-bloc-danger">
    <h3 class="param-libelle">VAPID</h3>
    <details class="config-vapid-details">
      <summary>Qu'est-ce que les clés VAPID ?</summary>
      <p class="param-aide">
        Les clés VAPID permettent d'authentifier le serveur auprès des services
        de notification push. Régénérer les clés invalide tous les abonnements
        existants : les utilisateurs concernés sont prévenus par email, avec le
        motif saisi, et devront se réabonner.
      </p>
    </details>
    <div
      v-for="cle in ['VAPID_PUBLIC_KEY', 'VAPID_PRIVATE_KEY']"
      :key="cle"
      class="config-groupe-item"
    >
      <div class="param-libelle-ligne">
        <span class="param-libelle">{{ cle }}</span>
        <BadgeConfiguration :presente="configParCle[cle]?.presente ?? false" />
      </div>
    </div>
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
          resultatVapid.nbAppareils > 1 ? "s ont été retirés" : " a été retiré"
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
          pas pu l'être (quota d'emails atteint ou envoi en échec) : consulter
          les logs admin pour les identifiants</template
        >.
      </p>
    </div>
  </div>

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
</template>

<script setup>
import { ref } from "vue";
import BadgeConfiguration from "./BadgeConfiguration.vue";
import { appelApi, lireJson } from "../../utils/api.js";
import { useDialog } from "../../composables/useDialog.js";
import { useToasts } from "../../composables/useToasts.js";
defineOptions({ name: "AdminConfigVapid" });

// Régénération des clés VAPID : le parent relit la configuration quand elle a abouti.
defineProps({
  configParCle: { type: Object, required: true },
});
const emit = defineEmits(["regenere"]);
const { afficherToast } = useToasts();
const {
  dialogRef: dialogVapidRef,
  ouvrir: ouvrirDialogVapidModal,
  fermer: fermerDialogVapid,
} = useDialog();

const motifVapid = ref("");
const resultatVapid = ref(null);

function ouvrirDialogVapid() {
  motifVapid.value = "";
  ouvrirDialogVapidModal();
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
      emit("regenere");
    } else {
      afficherToast(
        corps.erreur || "Impossible de générer les clés.",
        "erreur",
      );
    }
  } catch {
    afficherToast(
      "Impossible de générer les clés. Vérifiez votre connexion et réessayez.",
      "erreur",
    );
  }
}
</script>

<style scoped>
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
</style>
