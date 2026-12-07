<template>
  <section id="utilisateurs" class="admin-section">
    <div class="param-bloc">
      <h3 class="param-libelle">Créer un compte</h3>
      <form
        class="form-creer-utilisateur form-inline"
        @submit.prevent="creerUtilisateur"
      >
        <input
          v-model="nouvelEmail"
          type="email"
          required
          placeholder="adresse@email.fr"
          aria-label="Adresse email du nouvel utilisateur"
          autocomplete="off"
        />
        <button type="submit" class="bouton bouton-secondaire">Inviter</button>
      </form>
    </div>

    <div class="param-bloc">
      <h3 class="param-libelle">Invitations par les utilisateurs</h3>
      <p class="param-aide">
        Nombre d'invitations en attente qu'un utilisateur peut avoir en même
        temps, sauf réglage propre à son compte (0 coupe l'invitation).
      </p>
      <form class="form-inline" @submit.prevent="enregistrerPlafondDefaut">
        <label for="plafond-defaut">Plafond par défaut</label>
        <input
          id="plafond-defaut"
          v-model.number="plafondDefautSaisi"
          type="number"
          min="0"
          :max="PLAFOND_INVITATIONS_MAX"
          required
        />
        <button type="submit" class="bouton bouton-primaire">
          Enregistrer
        </button>
      </form>
    </div>

    <EtatChargement v-if="chargement" />
    <div v-else-if="utilisateurs.length" class="param-bloc">
      <h3 class="param-libelle">Utilisateurs ({{ total }})</h3>
      <ul class="user-liste">
        <li v-for="u in utilisateurs" :key="u.id" class="user-carte cadre">
          <div class="user-carte-entete">
            <div class="user-carte-info">
              <div class="user-carte-badges">
                <span v-if="u.username" class="badge badge-mono"
                  >@{{ u.username }}</span
                >
                <span v-if="u.role === 'admin'" class="badge badge-info"
                  >admin</span
                >
                <span
                  v-if="u.mustChangeCredentials"
                  class="badge badge-avertissement"
                  >activation en attente</span
                >
                <span
                  v-if="u.revocationAdminLe"
                  class="badge badge-avertissement"
                  >révocation
                  {{ joursAvantRevocation(u.revocationAdminLe) }}</span
                >
                <span v-if="u.verrouille" class="badge badge-danger"
                  >verrouillé</span
                >
              </div>
              <p v-if="u.displayUsername" class="user-carte-nom">
                {{ u.displayUsername }}
              </p>
              <p class="user-carte-email texte-note">{{ u.email }}</p>
              <p class="user-carte-activite">
                <span v-if="u.derniereActivite"
                  >Dernière activité :
                  {{ formaterInstant(u.derniereActivite) }}</span
                >
                <span v-else>Aucune session active</span>
              </p>
              <p class="user-carte-suivi">
                {{ u.nbArtistes }} artiste{{ u.nbArtistes !== 1 ? "s" : "" }},
                {{ u.nbSalles }} salle{{ u.nbSalles !== 1 ? "s" : "" }}
              </p>
              <p v-if="u.parrain" class="user-carte-suivi">
                Invité par @{{ u.parrain }}
              </p>
              <form
                class="form-inline"
                @submit.prevent="enregistrerPlafondUtilisateur(u)"
              >
                <label :for="'plafond-' + u.id" class="texte-note"
                  >Invitations en attente (défaut : {{ plafondDefaut }})</label
                >
                <input
                  :id="'plafond-' + u.id"
                  v-model.number="plafonds[u.id]"
                  type="number"
                  min="0"
                  :max="PLAFOND_INVITATIONS_MAX"
                  :placeholder="String(plafondDefaut)"
                />
                <button
                  type="submit"
                  class="bouton bouton-petit bouton-secondaire"
                >
                  Enregistrer le plafond
                </button>
                <button
                  v-if="u.plafondInvitations !== null"
                  type="button"
                  class="bouton bouton-petit bouton-secondaire"
                  @click="reinitialiserPlafondUtilisateur(u)"
                >
                  Revenir au défaut
                </button>
              </form>
            </div>
            <div
              v-if="u.id !== utilisateurCourantId"
              class="user-carte-actions"
            >
              <button
                type="button"
                class="bouton bouton-petit bouton-secondaire"
                @click="ouvrirModif(u.id)"
              >
                Modifier
              </button>
              <button
                type="button"
                class="bouton bouton-petit bouton-secondaire"
                @click="reinitMdp(u)"
              >
                Réinit. MDP
              </button>
              <button
                type="button"
                class="bouton bouton-petit bouton-secondaire"
                @click="reinitTotp(u)"
              >
                Réinit. 2FA
              </button>
              <button
                type="button"
                class="bouton bouton-danger bouton-petit"
                @click="revoquerSessions(u)"
              >
                Révoquer sessions
              </button>
              <button
                v-if="u.revocationAdminLe"
                type="button"
                class="bouton bouton-petit bouton-secondaire"
                @click="annulerRevocation(u)"
              >
                Annuler la révocation
              </button>
              <button
                v-if="!u.verrouille"
                type="button"
                class="bouton bouton-petit bouton-danger"
                @click="verrouillerCompte(u)"
              >
                Verrouiller
              </button>
              <button
                v-else
                type="button"
                class="bouton bouton-petit bouton-secondaire"
                @click="deverrouillerCompte(u)"
              >
                Déverrouiller
              </button>
              <button
                type="button"
                class="bouton bouton-petit bouton-danger"
                @click="ouvrirDialogSupprimer(u)"
              >
                Supprimer
              </button>
            </div>
          </div>
          <div
            :id="'modif-' + u.id"
            class="modif-ligne"
            :class="{ visible: modifOuverts.has(u.id) }"
          >
            <form
              class="form-modif-utilisateur"
              @submit.prevent="sauvegarderModif(u)"
            >
              <input
                v-model="modifData[u.id].nom"
                type="text"
                class="champ-compact"
                placeholder="Nom d'affichage"
                aria-label="Nom d'affichage de l'utilisateur"
              />
              <input
                v-model="modifData[u.id].email"
                type="email"
                class="champ-compact"
                placeholder="Email"
                aria-label="Adresse email de l'utilisateur"
              />
              <select
                v-model="modifData[u.id].role"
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
                @click="fermerModif(u.id)"
              >
                Annuler
              </button>
              <span v-if="modifErreurs[u.id]" class="erreur-modif">{{
                modifErreurs[u.id]
              }}</span>
            </form>
          </div>
        </li>
      </ul>

      <PaginationListe
        admin
        :page="page"
        :total-pages="totalPages"
        :total="total"
        libelle-total="utilisateurs"
        @changer="allerPage"
      />
    </div>
  </section>

  <dialog
    id="dialog-supprimer-user"
    ref="dialogSupprimerUserRef"
    aria-labelledby="titre-dialog-supprimer-user"
    aria-modal="true"
  >
    <h2 id="titre-dialog-supprimer-user" class="dialog-titre">
      Supprimer ce compte ?
    </h2>
    <p id="dialog-supprimer-user-nom" class="dialog-corps">
      {{ userASupprimer?.email }}
    </p>
    <div class="dialog-pied">
      <button
        id="dialog-supprimer-user-confirmer"
        type="button"
        class="bouton bouton-danger"
        @click="confirmerSuppression"
      >
        Supprimer
      </button>
      <button
        id="dialog-supprimer-user-annuler"
        type="button"
        class="bouton bouton-texte"
        @click="fermerDialogSupprimer"
      >
        Annuler
      </button>
    </div>
  </dialog>

  <dialog
    id="dialog-reinit-mdp"
    ref="dialogReinitMdpRef"
    aria-labelledby="titre-dialog-reinit-mdp"
    aria-modal="true"
  >
    <h2 id="titre-dialog-reinit-mdp" class="dialog-titre">
      Réinitialiser le mot de passe ?
    </h2>
    <p class="dialog-corps">
      Un email de réinitialisation sera envoyé à
      <strong>{{ userAReinitMdp?.email }}</strong
      >.
    </p>
    <div class="dialog-pied">
      <button
        id="dialog-reinit-mdp-confirmer"
        type="button"
        class="bouton bouton-primaire"
        @click="confirmerReinitMdp"
      >
        Envoyer
      </button>
      <button
        id="dialog-reinit-mdp-annuler"
        type="button"
        class="bouton bouton-texte"
        @click="fermerDialogReinitMdp"
      >
        Annuler
      </button>
    </div>
  </dialog>

  <dialog
    id="dialog-reinit-totp"
    ref="dialogReinitTotpRef"
    aria-labelledby="titre-dialog-reinit-totp"
    aria-modal="true"
  >
    <h2 id="titre-dialog-reinit-totp" class="dialog-titre">
      Désactiver la 2FA ?
    </h2>
    <p class="dialog-corps">
      La double authentification de
      <strong>{{ userAReinitTotp?.email }}</strong> sera désactivée.
    </p>
    <div class="dialog-pied">
      <button
        id="dialog-reinit-totp-confirmer"
        type="button"
        class="bouton bouton-danger"
        @click="confirmerReinitTotp"
      >
        Désactiver
      </button>
      <button
        id="dialog-reinit-totp-annuler"
        type="button"
        class="bouton bouton-texte"
        @click="fermerDialogReinitTotp"
      >
        Annuler
      </button>
    </div>
  </dialog>

  <dialog
    id="dialog-revoquer-sessions"
    ref="dialogRevoquerSessionsRef"
    aria-labelledby="titre-dialog-revoquer-sessions"
    aria-modal="true"
  >
    <h2 id="titre-dialog-revoquer-sessions" class="dialog-titre">
      Révoquer toutes les sessions ?
    </h2>
    <p class="dialog-corps">
      Toutes les sessions actives de
      <strong>{{ userARevoquerSessions?.email }}</strong> seront déconnectées.
    </p>
    <div class="dialog-pied">
      <button
        id="dialog-revoquer-sessions-confirmer"
        type="button"
        class="bouton bouton-danger"
        @click="confirmerRevoquerSessions"
      >
        Révoquer
      </button>
      <button
        id="dialog-revoquer-sessions-annuler"
        type="button"
        class="bouton bouton-texte"
        @click="fermerDialogRevoquerSessions"
      >
        Annuler
      </button>
    </div>
  </dialog>

  <dialog
    id="dialog-verrouiller-compte"
    ref="dialogVerrouillerCompteRef"
    aria-labelledby="titre-dialog-verrouiller-compte"
    aria-modal="true"
  >
    <h2 id="titre-dialog-verrouiller-compte" class="dialog-titre">
      Verrouiller ce compte ?
    </h2>
    <p class="dialog-corps">
      <strong>{{ userAVerrouiller?.email }}</strong> ne pourra plus se connecter
      et toutes ses sessions actives seront déconnectées.
    </p>
    <div class="dialog-pied">
      <button
        id="dialog-verrouiller-compte-confirmer"
        type="button"
        class="bouton bouton-danger"
        @click="confirmerVerrouillerCompte"
      >
        Verrouiller
      </button>
      <button
        id="dialog-verrouiller-compte-annuler"
        type="button"
        class="bouton bouton-texte"
        @click="fermerDialogVerrouillerCompte"
      >
        Annuler
      </button>
    </div>
  </dialog>

  <dialog
    id="dialog-confirmer-role"
    ref="dialogConfirmerRoleRef"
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
        @click="confirmerChangementRole"
      >
        Confirmer
      </button>
      <button
        id="dialog-confirmer-role-annuler"
        type="button"
        class="bouton bouton-texte"
        @click="fermerDialogConfirmerRole"
      >
        Annuler
      </button>
    </div>
  </dialog>

  <dialog
    id="dialog-invitation"
    ref="dialogInvitationRef"
    aria-labelledby="titre-dialog-invitation"
    aria-modal="true"
  >
    <h2 id="titre-dialog-invitation" class="dialog-titre">
      {{ lienInvitation ? "Compte créé" : "Invitation envoyée" }}
    </h2>
    <template v-if="lienInvitation">
      <p class="dialog-corps">
        Aucun service email n'est configuré : transmettez ce lien à
        <strong>{{ inviteEmail }}</strong> pour qu'il finalise son inscription.
        Il expire après utilisation.
      </p>
      <div class="dialog-lien">
        <input
          id="lien-invitation"
          type="text"
          readonly
          :value="lienInvitation"
          aria-label="Lien d'invitation"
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
        Un email d'invitation a été envoyé à <strong>{{ inviteEmail }}</strong
        >. Le lien est valable 7 jours.
      </p>
    </template>
    <div class="dialog-pied">
      <button
        id="btn-fermer-invitation"
        type="button"
        class="bouton bouton-secondaire"
        @click="fermerDialogInvitation"
      >
        Fermer
      </button>
    </div>
  </dialog>
</template>

<script setup>
import PaginationListe from "../PaginationListe.vue";
import { appelApi, lireJson } from "../../utils/api.js";
defineOptions({ name: "AdminUtilisateurs" });

import { ref, shallowRef, reactive, onMounted, computed } from "vue";
import EtatChargement from "../EtatChargement.vue";
import { useDialog } from "../../composables/useDialog.js";
import { useToasts } from "../../composables/useToasts.js";
import { formaterInstant } from "../../composables/useDates.js";

const { afficherToast } = useToasts();
const {
  dialogRef: dialogSupprimerUserRef,
  ouvrir: ouvrirDialogSupprimerModal,
  fermer: fermerDialogSupprimerModal,
} = useDialog();
const {
  dialogRef: dialogInvitationRef,
  ouvrir: ouvrirDialogInvitationModal,
  fermer: fermerDialogInvitationModal,
} = useDialog();
const {
  dialogRef: dialogReinitMdpRef,
  ouvrir: ouvrirDialogReinitMdpModal,
  fermer: fermerDialogReinitMdpModal,
} = useDialog();
const {
  dialogRef: dialogReinitTotpRef,
  ouvrir: ouvrirDialogReinitTotpModal,
  fermer: fermerDialogReinitTotpModal,
} = useDialog();
const {
  dialogRef: dialogRevoquerSessionsRef,
  ouvrir: ouvrirDialogRevoquerSessionsModal,
  fermer: fermerDialogRevoquerSessionsModal,
} = useDialog();
const {
  dialogRef: dialogConfirmerRoleRef,
  ouvrir: ouvrirDialogConfirmerRoleModal,
  fermer: fermerDialogConfirmerRoleModal,
} = useDialog();
const {
  dialogRef: dialogVerrouillerCompteRef,
  ouvrir: ouvrirDialogVerrouillerCompteModal,
  fermer: fermerDialogVerrouillerCompteModal,
} = useDialog();

const utilisateurs = shallowRef([]);
const page = ref(0);
const totalPages = ref(1);
const total = ref(0);
const chargement = ref(true);
const utilisateurCourantId = ref(null);
const nouvelEmail = ref("");
const modifOuverts = ref(new Set());
const modifData = reactive({});
const modifErreurs = reactive({});
const userASupprimer = ref(null);
const userAReinitMdp = ref(null);
const userAReinitTotp = ref(null);
const userARevoquerSessions = ref(null);
const userAVerrouiller = ref(null);
const inviteEmail = ref("");
const lienInvitation = ref("");
const modifEnAttenteRole = ref(null);
const PLAFOND_INVITATIONS_MAX = 50;
const plafondDefaut = ref(2);
const plafondDefautSaisi = ref(2);
const plafonds = reactive({});

async function chargerReglagesInvitations() {
  try {
    const rep = await appelApi("/api/admin/invitations/reglages");
    if (rep.ok) {
      const reglages = await lireJson(rep);
      plafondDefaut.value = reglages.plafondDefaut;
      plafondDefautSaisi.value = reglages.plafondDefaut;
    }
  } catch (_) {
    afficherToast(
      "Impossible de charger les réglages d'invitation.",
      "erreur",
    );
  }
}

async function enregistrerPlafondDefaut() {
  try {
    const rep = await appelApi("/api/admin/invitations/plafond-defaut", {
      method: "PUT",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ plafond: plafondDefautSaisi.value }),
    });
    if (rep.ok) {
      plafondDefaut.value = plafondDefautSaisi.value;
      afficherToast("Plafond par défaut enregistré.", "succes");
    } else {
      afficherToast(
        (await lireJson(rep)).erreur || "Plafond refusé.",
        "erreur",
      );
    }
  } catch {
    afficherToast(
      "Impossible d'enregistrer le plafond. Vérifiez votre connexion et réessayez.",
      "erreur",
    );
  }
}

async function envoyerPlafondUtilisateur(u, plafond) {
  let enregistre = false;
  try {
    const rep = await appelApi(
      `/api/admin/utilisateurs/${u.id}/plafond-invitations`,
      {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ plafond }),
      },
    );
    if (rep.ok) {
      afficherToast("Plafond d'invitations enregistré.", "succes");
      enregistre = true;
    } else {
      afficherToast(
        (await lireJson(rep)).erreur || "Plafond refusé.",
        "erreur",
      );
    }
  } catch {
    afficherToast(
      "Impossible d'enregistrer le plafond. Vérifiez votre connexion et réessayez.",
      "erreur",
    );
  }
  // Hors du try : un échec du rechargement n'est pas un échec de l'enregistrement.
  if (enregistre) await charger();
  return enregistre;
}

function enregistrerPlafondUtilisateur(u) {
  const valeur = plafonds[u.id];
  return envoyerPlafondUtilisateur(
    u,
    valeur === "" || valeur === undefined ? null : valeur,
  );
}

async function reinitialiserPlafondUtilisateur(u) {
  // Le champ ne repasse à « défaut » qu'une fois le serveur à jour.
  if (await envoyerPlafondUtilisateur(u, null)) plafonds[u.id] = undefined;
}

const texteConfirmationRole = computed(() => {
  if (!modifEnAttenteRole.value) return "";
  const { user: u, data: d } = modifEnAttenteRole.value;
  if (u.role === "admin" && d.role === "user") {
    return `La révocation de ${u.email} sera effective dans 7 jours. Un email de préavis lui sera envoyé.`;
  }
  return `${u.email} sera promu administrateur. Un email de confirmation lui sera envoyé.`;
});

function joursAvantRevocation(revocationAdminLe) {
  const diff = new Date(revocationAdminLe) - new Date();
  const jours = Math.ceil(diff / (1000 * 60 * 60 * 24));
  if (jours <= 0) return "imminente";
  return `dans ${jours} jour${jours > 1 ? "s" : ""}`;
}

async function charger() {
  try {
    const [repUsers, repProfil] = await Promise.all([
      appelApi(`/api/admin/utilisateurs?page=${page.value}`),
      appelApi("/api/user/profile"),
    ]);
    if (repUsers.ok) {
      const data = await lireJson(repUsers);
      utilisateurs.value = data.utilisateurs ?? [];
      page.value = data.page ?? 0;
      totalPages.value = data.totalPages ?? 1;
      total.value = data.total ?? 0;
      initialiserModifData();
    }
    if (repProfil.ok) {
      const profil = await lireJson(repProfil);
      utilisateurCourantId.value = profil.id ?? null;
    }
  } catch (_) {
    afficherToast("Impossible de charger les utilisateurs.", "erreur");
  } finally {
    chargement.value = false;
  }
}

function allerPage(n) {
  page.value = Math.max(0, Math.min(n, totalPages.value - 1));
  charger();
}

function initialiserModifData() {
  for (const u of utilisateurs.value) {
    plafonds[u.id] = u.plafondInvitations ?? undefined;
    if (!modifData[u.id]) {
      modifData[u.id] = {
        nom: u.displayUsername ?? "",
        email: u.email ?? "",
        role: u.role ?? "user",
      };
    }
  }
}

async function creerUtilisateur() {
  const email = nouvelEmail.value.trim();
  if (!email) return;
  try {
    const rep = await appelApi("/api/admin/utilisateurs", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ email }),
    });
    const corps = await lireJson(rep);
    if (rep.ok || rep.status === 201) {
      nouvelEmail.value = "";
      inviteEmail.value = corps.email ?? "";
      lienInvitation.value = corps.lienReset ?? "";
      ouvrirDialogInvitationModal();
      // trié par date de création croissante : le nouveau compte est toujours en dernière
      // page, jamais sur la page actuellement affichée dès que le nombre d'utilisateurs
      // dépasse une page.
      await rechargerUtilisateurs();
      if (page.value < totalPages.value - 1) {
        await allerPage(totalPages.value - 1);
      }
    } else {
      afficherToast(corps.erreur || "Impossible de créer le compte.", "erreur");
    }
  } catch {
    afficherToast("Impossible de créer le compte. Vérifiez votre connexion et réessayez.", "erreur");
  }
}

function copierLien() {
  if (navigator.clipboard) {
    navigator.clipboard.writeText(lienInvitation.value);
    afficherToast("Lien copié.", "succes");
  }
}

function fermerDialogInvitation() {
  fermerDialogInvitationModal();
}

// Ouverture/fermeture par intention explicite, pas par bascule : « Modifier » n'a jamais
// vocation à fermer, ni la fermeture après sauvegarde à rouvrir. Une bascule XOR se désynchronise
// dès qu'un clic manuel et la fermeture asynchrone après sauvegarde s'entrelacent (le clic peut
// fermer une édition en cours pendant qu'une sauvegarde précédente est encore en vol, laissant le
// formulaire fermé alors que l'utilisateur vient de cliquer « Modifier »).
function ouvrirModif(userId) {
  const s = new Set(modifOuverts.value);
  s.add(userId);
  modifOuverts.value = s;
}

function fermerModif(userId) {
  const s = new Set(modifOuverts.value);
  s.delete(userId);
  modifOuverts.value = s;
}

async function sauvegarderModif(u) {
  delete modifErreurs[u.id];
  const d = modifData[u.id];
  const roleChange = d.role !== u.role;

  if (roleChange) {
    modifEnAttenteRole.value = { user: u, data: { ...d } };
    ouvrirDialogConfirmerRoleModal();
    return;
  }

  await envoyerPatch(u, d);
}

async function envoyerPatch(u, d, messageSucces = "Utilisateur modifié.") {
  const corps = {};
  if (d.nom !== (u.displayUsername ?? "")) corps.nom = d.nom;
  if (d.email !== u.email) corps.email = d.email;
  if (d.role !== u.role) corps.role = d.role;

  if (Object.keys(corps).length === 0) {
    fermerModif(u.id);
    return;
  }

  try {
    const rep = await appelApi("/api/admin/utilisateurs/" + u.id, {
      method: "PATCH",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(corps),
    });
    const repCorps = await lireJson(rep);
    if (rep.ok) {
      fermerModif(u.id);
      await rechargerUtilisateurs();
      afficherToast(messageSucces, "succes");
    } else {
      modifErreurs[u.id] = repCorps.erreur || "Impossible de modifier le compte.";
    }
  } catch {
    modifErreurs[u.id] = "Impossible de modifier le compte. Vérifiez votre connexion et réessayez.";
  }
}

function fermerDialogConfirmerRole() {
  fermerDialogConfirmerRoleModal();
  modifEnAttenteRole.value = null;
}

// envoyer aussi nom/email (requête PATCH séparée) avant l'appel de révocation — PATCH
// /api/admin/utilisateurs/{id} délègue en interne à initierRevocationAdmin (transaction
// SERIALIZABLE + REQUIRES_NEW) quand role passe à "user" ; l'imbriquer dans la même transaction
// que la mise à jour nom/email épuise le pool de connexions (CannotCreateTransactionException,
// constaté en e2e). Deux requêtes séquentielles évitent cette imbrication.
async function confirmerChangementRole() {
  if (!modifEnAttenteRole.value) return;
  const { user: u, data: d } = modifEnAttenteRole.value;
  const retrograder = u.role === "admin" && d.role === "user";
  fermerDialogConfirmerRole();

  if (!retrograder) {
    await envoyerPatch(u, d);
    return;
  }

  try {
    const corpsNomEmail = {};
    if (d.nom !== (u.displayUsername ?? "")) corpsNomEmail.nom = d.nom;
    if (d.email !== u.email) corpsNomEmail.email = d.email;
    if (Object.keys(corpsNomEmail).length > 0) {
      const repNomEmail = await appelApi("/api/admin/utilisateurs/" + u.id, {
        method: "PATCH",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(corpsNomEmail),
      });
      if (!repNomEmail.ok) {
        const corpsErreur = await lireJson(repNomEmail);
        modifErreurs[u.id] = corpsErreur.erreur || "Impossible de changer le rôle.";
        return;
      }
    }

    const rep = await appelApi(
      "/api/admin/utilisateurs/" + u.id + "/revoquer-admin",
      { method: "POST" },
    );
    const corps = await lireJson(rep);
    if (rep.ok) {
      fermerModif(u.id);
      await rechargerUtilisateurs();
      afficherToast(
        "Révocation initiée. L'administrateur sera prévenu par email.",
        "succes",
      );
    } else {
      modifErreurs[u.id] = corps.erreur || "Impossible de changer le rôle.";
    }
  } catch {
    modifErreurs[u.id] = "Impossible de changer le rôle. Vérifiez votre connexion et réessayez.";
  }
}

async function annulerRevocation(u) {
  try {
    const rep = await appelApi(
      "/api/admin/utilisateurs/" + u.id + "/revoquer-admin",
      { method: "DELETE" },
    );
    const corps = await lireJson(rep);
    if (rep.ok) {
      await rechargerUtilisateurs();
      afficherToast("Révocation annulée.", "succes");
    } else {
      afficherToast(corps.erreur || "Impossible d'annuler la révocation.", "erreur");
    }
  } catch {
    afficherToast("Impossible d'annuler la révocation. Vérifiez votre connexion et réessayez.", "erreur");
  }
}

async function rechargerUtilisateurs() {
  try {
    const repUsers = await appelApi(
      `/api/admin/utilisateurs?page=${page.value}`,
    );
    if (repUsers.ok) {
      const data = await lireJson(repUsers);
      utilisateurs.value = data.utilisateurs ?? [];
      page.value = data.page ?? 0;
      totalPages.value = data.totalPages ?? 1;
      total.value = data.total ?? 0;
      initialiserModifData();
    }
  } catch {
    afficherToast("Impossible de recharger la liste des utilisateurs. Vérifiez votre connexion et réessayez.", "erreur");
  }
}

function reinitMdp(u) {
  userAReinitMdp.value = u;
  ouvrirDialogReinitMdpModal();
}

function fermerDialogReinitMdp() {
  fermerDialogReinitMdpModal();
  userAReinitMdp.value = null;
}

async function confirmerReinitMdp() {
  if (!userAReinitMdp.value) return;
  const userId = userAReinitMdp.value.id;
  fermerDialogReinitMdp();
  try {
    const rep = await appelApi(
      "/api/admin/utilisateurs/" + userId + "/reset-mdp",
      { method: "POST" },
    );
    const corps = await lireJson(rep);
    if (rep.ok) afficherToast("Email de réinitialisation envoyé.", "succes");
    else afficherToast(corps.erreur || "Impossible de réinitialiser le mot de passe.", "erreur");
  } catch {
    afficherToast("Impossible de réinitialiser le mot de passe. Vérifiez votre connexion et réessayez.", "erreur");
  }
}

function reinitTotp(u) {
  userAReinitTotp.value = u;
  ouvrirDialogReinitTotpModal();
}

function fermerDialogReinitTotp() {
  fermerDialogReinitTotpModal();
  userAReinitTotp.value = null;
}

async function confirmerReinitTotp() {
  if (!userAReinitTotp.value) return;
  const userId = userAReinitTotp.value.id;
  fermerDialogReinitTotp();
  try {
    const rep = await appelApi(
      "/api/admin/utilisateurs/" + userId + "/reset-totp",
      { method: "POST" },
    );
    const corps = await lireJson(rep);
    if (rep.ok)
      afficherToast(
        "Double authentification réinitialisée : l'utilisateur pourra se reconnecter sans code.",
        "succes",
      );
    else afficherToast(corps.erreur || "Impossible de réinitialiser la double authentification.", "erreur");
  } catch {
    afficherToast("Impossible de réinitialiser la double authentification. Vérifiez votre connexion et réessayez.", "erreur");
  }
}

function revoquerSessions(u) {
  userARevoquerSessions.value = u;
  ouvrirDialogRevoquerSessionsModal();
}

function fermerDialogRevoquerSessions() {
  fermerDialogRevoquerSessionsModal();
  userARevoquerSessions.value = null;
}

async function confirmerRevoquerSessions() {
  if (!userARevoquerSessions.value) return;
  const userId = userARevoquerSessions.value.id;
  fermerDialogRevoquerSessions();
  try {
    const rep = await appelApi(
      "/api/admin/utilisateurs/" + userId + "/revoquer-sessions",
      { method: "POST" },
    );
    const corps = await lireJson(rep);
    if (rep.ok) afficherToast("Sessions révoquées.", "succes");
    else afficherToast(corps.erreur || "Impossible de révoquer les sessions.", "erreur");
  } catch {
    afficherToast("Impossible de révoquer les sessions. Vérifiez votre connexion et réessayez.", "erreur");
  }
}

function verrouillerCompte(u) {
  userAVerrouiller.value = u;
  ouvrirDialogVerrouillerCompteModal();
}

function fermerDialogVerrouillerCompte() {
  fermerDialogVerrouillerCompteModal();
  userAVerrouiller.value = null;
}

async function confirmerVerrouillerCompte() {
  if (!userAVerrouiller.value) return;
  const userId = userAVerrouiller.value.id;
  fermerDialogVerrouillerCompte();
  try {
    const rep = await appelApi(
      "/api/admin/utilisateurs/" + userId + "/verrouiller",
      {
        method: "POST",
      },
    );
    const corps = await lireJson(rep);
    if (rep.ok) {
      await rechargerUtilisateurs();
      afficherToast("Compte verrouillé.", "succes");
    } else {
      afficherToast(corps.erreur || "Impossible de verrouiller le compte.", "erreur");
    }
  } catch {
    afficherToast("Impossible de verrouiller le compte. Vérifiez votre connexion et réessayez.", "erreur");
  }
}

async function deverrouillerCompte(u) {
  try {
    const rep = await appelApi(
      "/api/admin/utilisateurs/" + u.id + "/verrouiller",
      {
        method: "DELETE",
      },
    );
    const corps = await lireJson(rep);
    if (rep.ok) {
      await rechargerUtilisateurs();
      afficherToast("Compte déverrouillé.", "succes");
    } else {
      afficherToast(corps.erreur || "Impossible de déverrouiller le compte.", "erreur");
    }
  } catch {
    afficherToast("Impossible de déverrouiller le compte. Vérifiez votre connexion et réessayez.", "erreur");
  }
}

function ouvrirDialogSupprimer(u) {
  userASupprimer.value = u;
  ouvrirDialogSupprimerModal();
}

function fermerDialogSupprimer() {
  fermerDialogSupprimerModal();
  userASupprimer.value = null;
}

async function confirmerSuppression() {
  if (!userASupprimer.value) return;
  const userId = userASupprimer.value.id;
  fermerDialogSupprimer();
  try {
    const rep = await appelApi("/api/admin/utilisateurs/" + userId, {
      method: "DELETE",
    });
    const corps = await lireJson(rep);
    if (rep.ok) {
      // recharge plutôt qu'un simple filtre local : total/totalPages doivent rester
      // cohérents avec le serveur (pagination), pas seulement la page affichée.
      await rechargerUtilisateurs();
      afficherToast("Compte supprimé.", "succes");
    } else {
      afficherToast(corps.erreur || "Impossible de supprimer le compte.", "erreur");
    }
  } catch {
    afficherToast("Impossible de supprimer le compte. Vérifiez votre connexion et réessayez.", "erreur");
  }
}

onMounted(() => {
  charger();
  chargerReglagesInvitations();
});
</script>

<style scoped>
.user-liste {
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: var(--espace-4);
}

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
  font-size: var(--texte-xs);
  color: var(--fg-subtle);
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
