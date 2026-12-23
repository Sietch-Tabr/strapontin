<template>
  <dialog
    id="dialog-supprimer-user"
    ref="dialogSupprimer"
    aria-labelledby="titre-dialog-supprimer-user"
    aria-modal="true"
  >
    <h2 id="titre-dialog-supprimer-user" class="dialog-titre">
      Supprimer ce compte ?
    </h2>
    <p id="dialog-supprimer-user-nom" class="dialog-corps">
      {{ emails.supprimer }}
    </p>
    <div class="dialog-pied">
      <button
        id="dialog-supprimer-user-confirmer"
        type="button"
        class="bouton bouton-danger"
        @click="emit('confirmer', 'supprimer')"
      >
        Supprimer
      </button>
      <button
        id="dialog-supprimer-user-annuler"
        type="button"
        class="bouton bouton-texte"
        @click="emit('annuler', 'supprimer')"
      >
        Annuler
      </button>
    </div>
  </dialog>

  <dialog
    id="dialog-reinit-mdp"
    ref="dialogReinitMdp"
    aria-labelledby="titre-dialog-reinit-mdp"
    aria-modal="true"
  >
    <h2 id="titre-dialog-reinit-mdp" class="dialog-titre">
      Réinitialiser le mot de passe ?
    </h2>
    <p class="dialog-corps">
      Un email de réinitialisation sera envoyé à
      <strong>{{ emails.reinitMdp }}</strong>.
    </p>
    <div class="dialog-pied">
      <button
        id="dialog-reinit-mdp-confirmer"
        type="button"
        class="bouton bouton-primaire"
        @click="emit('confirmer', 'reinitMdp')"
      >
        Envoyer
      </button>
      <button
        id="dialog-reinit-mdp-annuler"
        type="button"
        class="bouton bouton-texte"
        @click="emit('annuler', 'reinitMdp')"
      >
        Annuler
      </button>
    </div>
  </dialog>

  <dialog
    id="dialog-reinit-totp"
    ref="dialogReinitTotp"
    aria-labelledby="titre-dialog-reinit-totp"
    aria-modal="true"
  >
    <h2 id="titre-dialog-reinit-totp" class="dialog-titre">
      Désactiver la 2FA ?
    </h2>
    <p class="dialog-corps">
      La double authentification de
      <strong>{{ emails.reinitTotp }}</strong> sera désactivée.
    </p>
    <div class="dialog-pied">
      <button
        id="dialog-reinit-totp-confirmer"
        type="button"
        class="bouton bouton-danger"
        @click="emit('confirmer', 'reinitTotp')"
      >
        Désactiver
      </button>
      <button
        id="dialog-reinit-totp-annuler"
        type="button"
        class="bouton bouton-texte"
        @click="emit('annuler', 'reinitTotp')"
      >
        Annuler
      </button>
    </div>
  </dialog>

  <dialog
    id="dialog-revoquer-sessions"
    ref="dialogRevoquerSessions"
    aria-labelledby="titre-dialog-revoquer-sessions"
    aria-modal="true"
  >
    <h2 id="titre-dialog-revoquer-sessions" class="dialog-titre">
      Révoquer toutes les sessions ?
    </h2>
    <p class="dialog-corps">
      Toutes les sessions actives de
      <strong>{{ emails.revoquerSessions }}</strong> seront déconnectées.
    </p>
    <div class="dialog-pied">
      <button
        id="dialog-revoquer-sessions-confirmer"
        type="button"
        class="bouton bouton-danger"
        @click="emit('confirmer', 'revoquerSessions')"
      >
        Révoquer
      </button>
      <button
        id="dialog-revoquer-sessions-annuler"
        type="button"
        class="bouton bouton-texte"
        @click="emit('annuler', 'revoquerSessions')"
      >
        Annuler
      </button>
    </div>
  </dialog>

  <dialog
    id="dialog-verrouiller-compte"
    ref="dialogVerrouiller"
    aria-labelledby="titre-dialog-verrouiller-compte"
    aria-modal="true"
  >
    <h2 id="titre-dialog-verrouiller-compte" class="dialog-titre">
      Verrouiller ce compte ?
    </h2>
    <p class="dialog-corps">
      <strong>{{ emails.verrouiller }}</strong> ne pourra plus se connecter et
      toutes ses sessions actives seront déconnectées.
    </p>
    <div class="dialog-pied">
      <button
        id="dialog-verrouiller-compte-confirmer"
        type="button"
        class="bouton bouton-danger"
        @click="emit('confirmer', 'verrouiller')"
      >
        Verrouiller
      </button>
      <button
        id="dialog-verrouiller-compte-annuler"
        type="button"
        class="bouton bouton-texte"
        @click="emit('annuler', 'verrouiller')"
      >
        Annuler
      </button>
    </div>
  </dialog>

  <dialog
    id="dialog-confirmer-role"
    ref="dialogRole"
    aria-labelledby="titre-dialog-confirmer-role"
    aria-modal="true"
  >
    <h2 id="titre-dialog-confirmer-role" class="dialog-titre">
      Confirmer le changement de rôle ?
    </h2>
    <p id="dialog-confirmer-role-texte" class="dialog-corps">
      {{ texteConfirmationRole }}
    </p>
    <div class="dialog-pied">
      <button
        id="dialog-confirmer-role-ok"
        type="button"
        class="bouton bouton-primaire"
        @click="emit('confirmer', 'role')"
      >
        Confirmer
      </button>
      <button
        id="dialog-confirmer-role-annuler"
        type="button"
        class="bouton bouton-texte"
        @click="emit('annuler', 'role')"
      >
        Annuler
      </button>
    </div>
  </dialog>

  <dialog
    id="dialog-invitation"
    ref="dialogInvitation"
    aria-labelledby="titre-dialog-invitation"
    aria-modal="true"
  >
    <h2 id="titre-dialog-invitation" class="dialog-titre">
      {{ lienInvitation ? "Lien à transmettre" : "Invitation envoyée" }}
    </h2>
    <template v-if="lienInvitation">
      <p class="dialog-corps">
        L'e-mail n'a pas pu être envoyé : transmettez ce lien à
        <strong>{{ inviteEmail }}</strong>. Il expire après utilisation.
      </p>
      <div class="dialog-lien">
        <input
          id="lien-invitation"
          type="text"
          readonly
          :value="lienInvitation"
          aria-label="Lien à transmettre"
        />
        <button
          type="button"
          class="bouton bouton-secondaire"
          @click="copierLien"
        >
          Copier
        </button>
      </div>
    </template>
    <template v-else>
      <p class="dialog-corps">
        Un email d'invitation a été envoyé à <strong>{{ inviteEmail }}</strong>.
        Le lien est valable 7 jours.
      </p>
    </template>
    <div class="dialog-pied">
      <button
        id="btn-fermer-invitation"
        type="button"
        class="bouton bouton-secondaire"
        @click="emit('annuler', 'invitation')"
      >
        Fermer
      </button>
    </div>
  </dialog>
</template>

<script setup>
import { ref } from "vue";
import { useToasts } from "../../composables/useToasts.js";
defineOptions({ name: "AdminUtilisateursDialogues" });

// Les sept dialogues de l'onglet Utilisateurs, avec leurs identifiants fixes (une instance par
// page) : le parent garde l'état et les appels, ouvre et ferme par nom.
const props = defineProps({
  emails: { type: Object, required: true },
  texteConfirmationRole: { type: String, default: "" },
  inviteEmail: { type: String, default: "" },
  lienInvitation: { type: String, default: "" },
});
const emit = defineEmits(["confirmer", "annuler"]);
const { afficherToast } = useToasts();

const dialogSupprimer = ref(null);
const dialogReinitMdp = ref(null);
const dialogReinitTotp = ref(null);
const dialogRevoquerSessions = ref(null);
const dialogVerrouiller = ref(null);
const dialogRole = ref(null);
const dialogInvitation = ref(null);
const dialogues = {
  supprimer: dialogSupprimer,
  reinitMdp: dialogReinitMdp,
  reinitTotp: dialogReinitTotp,
  revoquerSessions: dialogRevoquerSessions,
  verrouiller: dialogVerrouiller,
  role: dialogRole,
  invitation: dialogInvitation,
};

function ouvrir(nom) {
  dialogues[nom].value?.showModal();
}

function fermer(nom) {
  dialogues[nom].value?.close();
}

async function copierLien() {
  try {
    await navigator.clipboard.writeText(props.lienInvitation);
    afficherToast("Lien copié.", "succes");
  } catch {
    afficherToast("Copie impossible : sélectionnez le lien.", "erreur");
  }
}

defineExpose({ ouvrir, fermer });
</script>

<style scoped>
.dialog-lien {
  display: flex;
  gap: var(--espace-4);
  margin-bottom: var(--espace-6);
}

.dialog-lien input {
  flex: 1;
  font-family: ui-monospace, monospace;
  font-size: var(--texte-s);
}
</style>
