<template>
  <li class="user-carte cadre">
    <div class="user-carte-entete">
      <div class="user-carte-info">
        <div class="user-carte-badges">
          <span v-if="user.username" class="badge badge-mono"
            >@{{ user.username }}</span
          >
          <span v-if="user.role === 'admin'" class="badge badge-info"
            >admin</span
          >
          <span
            v-if="user.mustChangeCredentials"
            class="badge badge-avertissement"
            >activation en attente</span
          >
          <span v-if="user.revocationAdminLe" class="badge badge-avertissement"
            >révocation {{ joursAvantRevocation(user.revocationAdminLe) }}</span
          >
          <span v-if="user.verrouille" class="badge badge-danger"
            >verrouillé</span
          >
        </div>
        <p v-if="user.displayUsername" class="user-carte-nom">
          {{ user.displayUsername }}
        </p>
        <p class="user-carte-email texte-note">{{ user.email }}</p>
        <p class="user-carte-activite texte-discret">
          <span v-if="user.derniereActivite"
            >Dernière activité :
            {{ formaterInstant(user.derniereActivite) }}</span
          >
          <span v-else>Aucune session active</span>
        </p>
        <p class="user-carte-suivi">
          {{ user.nbArtistes }} artiste{{ user.nbArtistes !== 1 ? "s" : "" }},
          {{ user.nbSalles }} salle{{ user.nbSalles !== 1 ? "s" : "" }}
        </p>
        <p v-if="user.parrain" class="user-carte-suivi">
          Invité par @{{ user.parrain }}
        </p>
        <form class="form-inline" @submit.prevent="enregistrerPlafond">
          <label :for="'plafond-' + user.id" class="texte-note"
            >Invitations en attente (défaut : {{ plafondDefaut }})</label
          >
          <input
            :id="'plafond-' + user.id"
            v-model.number="plafondSaisi"
            type="number"
            min="0"
            :max="plafondMax"
            :placeholder="String(plafondDefaut)"
          />
          <button type="submit" class="bouton bouton-petit bouton-secondaire">
            Enregistrer le plafond
          </button>
          <button
            v-if="user.plafondInvitations !== null"
            type="button"
            class="bouton bouton-petit bouton-secondaire"
            @click="emit('reinitialiser-plafond')"
          >
            Revenir au défaut
          </button>
        </form>
      </div>
      <div v-if="!estCourant" class="user-carte-actions">
        <button
          type="button"
          class="bouton bouton-petit bouton-secondaire"
          @click="emit('ouvrir-modif')"
        >
          Modifier
        </button>
        <button
          type="button"
          class="bouton bouton-petit bouton-secondaire"
          @click="emit('reinit-mdp')"
        >
          Réinit. MDP
        </button>
        <button
          type="button"
          class="bouton bouton-petit bouton-secondaire"
          @click="emit('reinit-totp')"
        >
          Réinit. 2FA
        </button>
        <button
          type="button"
          class="bouton bouton-danger bouton-petit"
          @click="emit('revoquer-sessions')"
        >
          Révoquer sessions
        </button>
        <button
          v-if="user.revocationAdminLe"
          type="button"
          class="bouton bouton-petit bouton-secondaire"
          @click="emit('annuler-revocation')"
        >
          Annuler la révocation
        </button>
        <button
          v-if="!user.verrouille"
          type="button"
          class="bouton bouton-petit bouton-danger"
          @click="emit('verrouiller')"
        >
          Verrouiller
        </button>
        <button
          v-else
          type="button"
          class="bouton bouton-petit bouton-secondaire"
          @click="emit('deverrouiller')"
        >
          Déverrouiller
        </button>
        <button
          type="button"
          class="bouton bouton-petit bouton-danger"
          @click="emit('supprimer')"
        >
          Supprimer
        </button>
      </div>
    </div>
    <div
      :id="'modif-' + user.id"
      class="modif-ligne"
      :class="{ visible: modifOuvert }"
    >
      <form
        class="form-modif-utilisateur"
        @submit.prevent="emit('sauvegarder-modif', { ...modif })"
      >
        <input
          v-model="modif.nom"
          type="text"
          class="champ-compact"
          placeholder="Nom d'affichage"
          aria-label="Nom d'affichage de l'utilisateur"
        />
        <input
          v-model="modif.email"
          type="email"
          class="champ-compact"
          placeholder="Email"
          aria-label="Adresse email de l'utilisateur"
        />
        <select
          v-model="modif.role"
          class="champ-compact"
          aria-label="Rôle de l'utilisateur"
        >
          <option value="user">user</option>
          <option value="admin">admin</option>
        </select>
        <button type="submit" class="bouton bouton-petit bouton-primaire">
          Enregistrer
        </button>
        <button
          type="button"
          class="bouton bouton-texte bouton-petit"
          @click="abandonnerModif"
        >
          Annuler
        </button>
        <span v-if="modifErreur" class="erreur-modif">{{ modifErreur }}</span>
      </form>
    </div>
  </li>
</template>

<script setup>
import { reactive, ref, watch } from "vue";
import { formaterInstant } from "../../composables/useDates.js";
defineOptions({ name: "AdminUtilisateurCarte" });

// Carte d'un compte : l'état des champs d'édition est local (il survit au rechargement de la
// liste tant que la carte garde sa clé), le parent porte les actions et leurs confirmations.
const props = defineProps({
  user: { type: Object, required: true },
  estCourant: { type: Boolean, default: false },
  plafondDefaut: { type: Number, required: true },
  plafondMax: { type: Number, required: true },
  modifOuvert: { type: Boolean, default: false },
  modifErreur: { type: String, default: "" },
});
const emit = defineEmits([
  "ouvrir-modif",
  "fermer-modif",
  "sauvegarder-modif",
  "enregistrer-plafond",
  "reinitialiser-plafond",
  "reinit-mdp",
  "reinit-totp",
  "revoquer-sessions",
  "annuler-revocation",
  "verrouiller",
  "deverrouiller",
  "supprimer",
]);

const modif = reactive({
  nom: props.user.displayUsername ?? "",
  email: props.user.email ?? "",
  role: props.user.role ?? "user",
});

function abandonnerModif() {
  modif.nom = props.user.displayUsername ?? "";
  modif.email = props.user.email ?? "";
  modif.role = props.user.role ?? "user";
  emit("fermer-modif");
}

// Chaque rechargement remplace l'objet du compte : le plafond saisi revient alors à la valeur
// du serveur.
const plafondSaisi = ref(undefined);
// Un champ n'est réaligné que si sa valeur a changé côté serveur : un rechargement
// n'efface pas une saisie en cours.
watch(
  () => props.user.displayUsername,
  (nom) => (modif.nom = nom ?? ""),
);
watch(
  () => props.user.email,
  (email) => (modif.email = email ?? ""),
);
watch(
  () => props.user.role,
  (role) => (modif.role = role ?? "user"),
);
watch(
  () => props.user,
  (user) => {
    plafondSaisi.value = user.plafondInvitations ?? undefined;
  },
  { immediate: true },
);

function enregistrerPlafond() {
  const valeur = plafondSaisi.value;
  emit(
    "enregistrer-plafond",
    valeur === "" || valeur === undefined ? null : valeur,
  );
}

function joursAvantRevocation(revocationAdminLe) {
  const diff = new Date(revocationAdminLe) - new Date();
  const jours = Math.ceil(diff / (1000 * 60 * 60 * 24));
  if (jours <= 0) return "imminente";
  return `dans ${jours} jour${jours > 1 ? "s" : ""}`;
}
</script>

<style scoped>
.user-carte {
  overflow: hidden;
}

.user-carte-entete {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  padding: var(--espace-6) var(--espace-8);
  gap: var(--espace-8);
  flex-wrap: wrap;
}

@media (width >= 521px) {
  .user-carte-entete {
    flex-wrap: nowrap;
  }
}

.user-carte-info {
  min-width: 0;
  flex: 1;
}

.user-carte-badges {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--espace-3);
  margin-bottom: var(--espace-2);
}

.user-carte-email {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.user-carte-activite {
  margin-top: var(--espace-1);
}

.user-carte-actions {
  display: flex;
  align-items: center;
  gap: var(--espace-2);
  flex-shrink: 0;
  width: 100%;
  justify-content: flex-end;
  flex-wrap: wrap;
}

@media (width >= 521px) {
  .user-carte-actions {
    width: auto;
    justify-content: normal;
    flex-wrap: nowrap;
  }
}

.modif-ligne {
  border-top: 1px solid var(--border);
  padding: var(--espace-6) var(--espace-8);
  background: var(--bg-card);
  display: none;
}

.modif-ligne.visible {
  display: block;
}

.form-modif-utilisateur {
  display: flex;
  flex-wrap: wrap;
  gap: var(--espace-4);
  align-items: center;
  max-width: 28rem;
}

.form-modif-utilisateur input,
.form-modif-utilisateur select {
  width: auto;
}

.form-modif-utilisateur input[name="nom"] {
  width: 9rem;
  max-width: 100%;
}

.form-modif-utilisateur input[name="email"] {
  width: 12rem;
  max-width: 100%;
}

.erreur-modif {
  font-size: var(--texte-xs);
  color: var(--danger);
}
</style>
