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
        <AdminUtilisateurCarte
          v-for="u in utilisateurs"
          :key="u.id"
          :user="u"
          :est-courant="u.id === utilisateurCourantId"
          :plafond-defaut="plafondDefaut"
          :plafond-max="PLAFOND_INVITATIONS_MAX"
          :modif-ouvert="modifOuverts.has(u.id)"
          :modif-erreur="modifErreurs[u.id] ?? ''"
          @ouvrir-modif="ouvrirModif(u.id)"
          @fermer-modif="fermerModif(u.id)"
          @sauvegarder-modif="(donnees) => sauvegarderModif(u, donnees)"
          @enregistrer-plafond="
            (plafond) => envoyerPlafondUtilisateur(u, plafond)
          "
          @reinitialiser-plafond="reinitialiserPlafondUtilisateur(u)"
          @reinit-mdp="ouvrirDialogue('reinitMdp', u)"
          @reinit-totp="ouvrirDialogue('reinitTotp', u)"
          @revoquer-sessions="ouvrirDialogue('revoquerSessions', u)"
          @annuler-revocation="annulerRevocation(u)"
          @verrouiller="ouvrirDialogue('verrouiller', u)"
          @deverrouiller="deverrouillerCompte(u)"
          @supprimer="ouvrirDialogue('supprimer', u)"
        />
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

  <DialogueIdentiteAdmin ref="identiteRef" :totp-actif="totpActif" />
  <AdminUtilisateursDialogues
    ref="dialoguesRef"
    :emails="emails"
    :texte-confirmation-role="texteConfirmationRole"
    :invite-email="inviteEmail"
    :lien-invitation="lienInvitation"
    @confirmer="confirmerDialogue"
    @annuler="fermerDialogue"
  />
</template>

<script setup>
import { pageVidee } from "../../utils/pageVidee.js";
import { useRafraichirAuRetour } from "../../composables/useRafraichirAuRetour.js";
import PaginationListe from "../PaginationListe.vue";
import { appelApi, lireJson } from "../../utils/api.js";
defineOptions({ name: "AdminUtilisateurs" });

import { ref, shallowRef, reactive, onMounted, computed } from "vue";
import EtatChargement from "../EtatChargement.vue";
import AdminUtilisateurCarte from "./AdminUtilisateurCarte.vue";
import AdminUtilisateursDialogues from "./AdminUtilisateursDialogues.vue";
import DialogueIdentiteAdmin from "./DialogueIdentiteAdmin.vue";
import { useToasts } from "../../composables/useToasts.js";

const { afficherToast } = useToasts();
const MESSAGE_CONNEXION = "Vérifiez votre connexion et réessayez.";

const dialoguesRef = ref(null);
const identiteRef = ref(null);
const totpActif = ref(false);
const utilisateurs = shallowRef([]);
const page = ref(0);
const totalPages = ref(1);
const total = ref(0);
const chargement = ref(true);
const utilisateurCourantId = ref(null);
const nouvelEmail = ref("");
const modifOuverts = ref(new Set());
const modifErreurs = reactive({});
// Compte visé par chaque dialogue de confirmation, vide tant que le dialogue est fermé.
const cibles = reactive({
  supprimer: null,
  reinitMdp: null,
  reinitTotp: null,
  revoquerSessions: null,
  verrouiller: null,
});
const emails = computed(() =>
  Object.fromEntries(
    Object.entries(cibles).map(([nom, user]) => [nom, user?.email]),
  ),
);
const inviteEmail = ref("");
const lienInvitation = ref("");
const modifEnAttenteRole = ref(null);
const PLAFOND_INVITATIONS_MAX = 50;
const plafondDefaut = ref(2);
const plafondDefautSaisi = ref(2);

async function chargerReglagesInvitations() {
  try {
    const rep = await appelApi("/api/admin/invitations/reglages");
    if (rep.ok) {
      const reglages = await lireJson(rep);
      plafondDefaut.value = reglages.plafondDefaut;
      plafondDefautSaisi.value = reglages.plafondDefaut;
    }
  } catch (_) {
    afficherToast("Impossible de charger les réglages d'invitation.", "erreur");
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
      `Impossible d'enregistrer le plafond. ${MESSAGE_CONNEXION}`,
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
      `Impossible d'enregistrer le plafond. ${MESSAGE_CONNEXION}`,
      "erreur",
    );
  }
  // Hors du try : un échec du rechargement n'est pas un échec de l'enregistrement.
  if (enregistre) await rechargerUtilisateurs();
}

function reinitialiserPlafondUtilisateur(u) {
  return envoyerPlafondUtilisateur(u, null);
}

const texteConfirmationRole = computed(() => {
  if (!modifEnAttenteRole.value) return "";
  const { user: u, data: d } = modifEnAttenteRole.value;
  if (u.role === "admin" && d.role === "user") {
    return `La révocation de ${u.email} sera effective dans 7 jours. Un email de préavis lui sera envoyé.`;
  }
  return `${u.email} sera promu administrateur. Un email de confirmation lui sera envoyé.`;
});

function appliquerPage(data) {
  utilisateurs.value = data.utilisateurs ?? [];
  page.value = data.page ?? 0;
  totalPages.value = data.totalPages ?? 1;
  total.value = data.total ?? 0;
  const precedente = pageVidee(
    utilisateurs.value.length,
    page.value,
    totalPages.value,
  );
  if (precedente === null) return;
  page.value = precedente;
  rechargerUtilisateurs();
}

async function charger() {
  try {
    const [repUsers, repProfil] = await Promise.all([
      appelApi(`/api/admin/utilisateurs?page=${page.value}`),
      appelApi("/api/user/profile"),
    ]);
    if (repUsers.ok) appliquerPage(await lireJson(repUsers));
    if (repProfil.ok) {
      const profil = await lireJson(repProfil);
      utilisateurCourantId.value = profil.id ?? null;
      totpActif.value = profil.twoFactorActif === true;
    }
  } catch (_) {
    afficherToast("Impossible de charger les utilisateurs.", "erreur");
  } finally {
    chargement.value = false;
  }
}

async function rechargerUtilisateurs() {
  try {
    const rep = await appelApi(`/api/admin/utilisateurs?page=${page.value}`);
    if (rep.ok) appliquerPage(await lireJson(rep));
  } catch {
    afficherToast(
      `Impossible de recharger la liste des utilisateurs. ${MESSAGE_CONNEXION}`,
      "erreur",
    );
  }
}

function allerPage(n) {
  page.value = Math.max(0, Math.min(n, totalPages.value - 1));
  charger();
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
      dialoguesRef.value.ouvrir("invitation");
      // Tri par date de création : le nouveau compte est en dernière page, pas forcément
      // celle affichée.
      await rechargerUtilisateurs();
      if (page.value < totalPages.value - 1) {
        await allerPage(totalPages.value - 1);
      }
    } else {
      afficherToast(corps.erreur || "Impossible de créer le compte.", "erreur");
    }
  } catch {
    afficherToast(
      `Impossible de créer le compte. ${MESSAGE_CONNEXION}`,
      "erreur",
    );
  }
}

// Ouverture et fermeture explicites, pas de bascule : une bascule se désynchronise quand un
// clic et la fermeture asynchrone après sauvegarde s'entrelacent.
function ouvrirModif(userId) {
  const s = new Set(modifOuverts.value);
  s.add(userId);
  modifOuverts.value = s;
}

function fermerModif(userId) {
  const s = new Set(modifOuverts.value);
  s.delete(userId);
  modifOuverts.value = s;
  delete modifErreurs[userId];
}

async function sauvegarderModif(u, donnees) {
  delete modifErreurs[u.id];

  if (donnees.role !== u.role) {
    modifEnAttenteRole.value = { user: u, data: donnees };
    dialoguesRef.value.ouvrir("role");
    return;
  }

  await envoyerPatch(u, donnees);
}

// Champs de nom et d'email réellement modifiés, vide si rien n'a changé.
function champsModifies(u, d) {
  const corps = {};
  if (d.nom !== (u.displayUsername ?? "")) corps.nom = d.nom;
  if (d.email !== u.email) corps.email = d.email;
  return corps;
}

async function envoyerPatch(u, d, messageSucces = "Utilisateur modifié.") {
  const corps = champsModifies(u, d);
  if (d.role !== u.role) corps.role = d.role;

  if (Object.keys(corps).length === 0) {
    fermerModif(u.id);
    return;
  }

  // L'adresse et la promotion donnent la main sur un compte : le serveur exige une preuve.
  if (corps.email || corps.role === "admin") {
    const preuve = await identiteRef.value.demander();
    if (!preuve) return;
    Object.assign(corps, preuve);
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
      modifErreurs[u.id] =
        repCorps.erreur || "Impossible de modifier le compte.";
    }
  } catch {
    modifErreurs[u.id] =
      `Impossible de modifier le compte. ${MESSAGE_CONNEXION}`;
  }
}

// Nom et email partent dans un PATCH distinct, avant la révocation : imbriquer les deux dans une
// même transaction épuise le pool de connexions (constaté en e2e).
async function confirmerChangementRole() {
  if (!modifEnAttenteRole.value) return;
  const { user: u, data: d } = modifEnAttenteRole.value;
  const retrograder = u.role === "admin" && d.role === "user";
  fermerDialogue("role");

  if (!retrograder) {
    await envoyerPatch(u, d);
    return;
  }

  try {
    const corpsNomEmail = champsModifies(u, d);
    if (corpsNomEmail.email) {
      const preuve = await identiteRef.value.demander();
      if (!preuve) return;
      Object.assign(corpsNomEmail, preuve);
    }
    if (Object.keys(corpsNomEmail).length > 0) {
      const repNomEmail = await appelApi("/api/admin/utilisateurs/" + u.id, {
        method: "PATCH",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(corpsNomEmail),
      });
      if (!repNomEmail.ok) {
        const corpsErreur = await lireJson(repNomEmail);
        modifErreurs[u.id] =
          corpsErreur.erreur || "Impossible de changer le rôle.";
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
    modifErreurs[u.id] = `Impossible de changer le rôle. ${MESSAGE_CONNEXION}`;
  }
}

// Appel d'une action sur un compte : toast de succès, rechargement de la liste si demandé,
// message du serveur sinon.
async function actionSurCompte(
  userId,
  { suffixe = "", methode = "POST", succes, echec, recharger = false, preuve },
) {
  try {
    const options = { method: methode };
    if (preuve) {
      options.headers = { "Content-Type": "application/json" };
      options.body = JSON.stringify(preuve);
    }
    const rep = await appelApi(
      `/api/admin/utilisateurs/${userId}${suffixe}`,
      options,
    );
    const corps = await lireJson(rep);
    if (rep.ok) {
      if (recharger) await rechargerUtilisateurs();
      if (corps.lienReset) {
        inviteEmail.value = corps.email ?? "";
        lienInvitation.value = corps.lienReset;
        dialoguesRef.value.ouvrir("invitation");
      } else {
        afficherToast(succes, "succes");
      }
    } else {
      afficherToast(corps.erreur || echec, "erreur");
    }
  } catch {
    afficherToast(`${echec} ${MESSAGE_CONNEXION}`, "erreur");
  }
}

function annulerRevocation(u) {
  return actionSurCompte(u.id, {
    suffixe: "/revoquer-admin",
    methode: "DELETE",
    succes: "Révocation annulée.",
    echec: "Impossible d'annuler la révocation.",
    recharger: true,
  });
}

function deverrouillerCompte(u) {
  return actionSurCompte(u.id, {
    suffixe: "/verrouiller",
    methode: "DELETE",
    succes: "Compte déverrouillé.",
    echec: "Impossible de déverrouiller le compte.",
    recharger: true,
  });
}

// Action de chaque dialogue de confirmation, appliquée au compte retenu à l'ouverture.
const ACTIONS_CONFIRMEES = {
  reinitMdp: (id, preuve) =>
    actionSurCompte(id, {
      preuve,
      suffixe: "/reset-mdp",
      succes: "Email de réinitialisation envoyé.",
      echec: "Impossible de réinitialiser le mot de passe.",
    }),
  reinitTotp: (id, preuve) =>
    actionSurCompte(id, {
      preuve,
      suffixe: "/reset-totp",
      succes:
        "Double authentification réinitialisée : l'utilisateur pourra se reconnecter sans code.",
      echec: "Impossible de réinitialiser la double authentification.",
    }),
  revoquerSessions: (id) =>
    actionSurCompte(id, {
      suffixe: "/revoquer-sessions",
      succes: "Sessions révoquées.",
      echec: "Impossible de révoquer les sessions.",
    }),
  verrouiller: (id) =>
    actionSurCompte(id, {
      suffixe: "/verrouiller",
      succes: "Compte verrouillé.",
      echec: "Impossible de verrouiller le compte.",
      recharger: true,
    }),
  // Rechargement plutôt qu'un filtre local : total et pagination restent ceux du serveur.
  supprimer: (id, preuve) =>
    actionSurCompte(id, {
      preuve,
      methode: "DELETE",
      succes: "Compte supprimé.",
      echec: "Impossible de supprimer le compte.",
      recharger: true,
    }),
};

const ACTIONS_AVEC_PREUVE = new Set(["supprimer", "reinitMdp", "reinitTotp"]);

function ouvrirDialogue(nom, u) {
  cibles[nom] = u;
  dialoguesRef.value.ouvrir(nom);
}

function fermerDialogue(nom) {
  dialoguesRef.value.fermer(nom);
  if (nom === "role") modifEnAttenteRole.value = null;
  else if (nom in cibles) cibles[nom] = null;
}

async function confirmerDialogue(nom) {
  if (nom === "role") {
    await confirmerChangementRole();
    return;
  }
  const cible = cibles[nom];
  if (!cible) return;
  fermerDialogue(nom);
  let preuve;
  if (ACTIONS_AVEC_PREUVE.has(nom)) {
    preuve = await identiteRef.value.demander();
    if (!preuve) return;
  }
  await ACTIONS_CONFIRMEES[nom](cible.id, preuve);
}

onMounted(() => {
  charger();
  chargerReglagesInvitations();
});
useRafraichirAuRetour(charger);
</script>

<style scoped>
.user-liste {
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: var(--espace-4);
}
</style>
