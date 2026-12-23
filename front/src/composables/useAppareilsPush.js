import { ref, computed } from "vue";
import { appelApi, lireJson } from "../utils/api.js";
import { useToasts } from "./useToasts.js";
import { abonnerAppareil, pushPrisEnCharge } from "./useAbonnementPush.js";

/**
 * État et appels réseau des appareils push du compte (abonnement, test, révocation).
 * {@code apresRetrait} est rappelé quand un appareil disparaît : le formulaire décide alors
 * s'il doit décocher le canal push.
 */
export function useAppareilsPush({ signal, apresRetrait }) {
  const { afficherToast } = useToasts();
  const pushSupporte = ref(false);
  const vapidDisponible = ref(false);
  const pushPermission = ref("default");
  const endpointNavigateur = ref(null);
  // Appareils abonnés du compte, tous navigateurs confondus.
  const abonnements = ref([]);
  const nbAppareilsAbonnes = computed(() => abonnements.value.length);
  const pushAbonne = computed(
    () =>
      endpointNavigateur.value !== null &&
      abonnements.value.some((a) => a.endpoint === endpointNavigateur.value),
  );
  const pushNonEnregistre = computed(
    () => endpointNavigateur.value !== null && !pushAbonne.value,
  );
  const messagePush = ref("");
  const pushEnCours = ref(false);
  const testEnCours = ref(false);
  let swRegistration = null;
  let cleVapidPublique = null;
  async function chargerAbonnements() {
    try {
      const rep = await appelApi("/api/push/abonnements", {
        signal: signal,
      });
      if (rep.ok) abonnements.value = await lireJson(rep);
    } catch (e) {
      if (e.name !== "AbortError") {
        afficherToast("Impossible de charger les appareils push.", "erreur");
      }
    }
  }

  async function initialiserPush(vapid) {
    vapidDisponible.value = vapid.disponible;
    cleVapidPublique = vapid.clePublique;
    if (!pushPrisEnCharge()) {
      pushSupporte.value = false;
      return;
    }
    pushSupporte.value = true;
    pushPermission.value = Notification.permission;

    if (vapidDisponible.value && pushPermission.value !== "denied") {
      try {
        swRegistration = await navigator.serviceWorker.ready;
        const abonnement = await swRegistration.pushManager.getSubscription();
        endpointNavigateur.value = abonnement?.endpoint ?? null;
      } catch (_) {
        endpointNavigateur.value = null;
      }
    }
  }

  async function abonnerPush() {
    if (!swRegistration || !cleVapidPublique) {
      messagePush.value =
        "Les notifications push ne sont pas disponibles sur cet appareil.";
      return false;
    }
    pushEnCours.value = true;
    try {
      const resultat = await abonnerAppareil(cleVapidPublique, signal);
      if (resultat.statut === "refuse") {
        pushPermission.value = resultat.permission;
        return false;
      }
      if (resultat.statut === "ok") {
        endpointNavigateur.value = resultat.endpoint;
        await chargerAbonnements();
        afficherToast("Notifications push activées.", "succes");
        return true;
      }
      afficherToast(
        resultat.message ||
          "Impossible d'activer les notifications push sur cet appareil.",
        "erreur",
      );
      return false;
    } catch (_) {
      afficherToast(
        "Impossible d'activer les notifications push sur cet appareil.",
        "erreur",
      );
      return false;
    } finally {
      pushEnCours.value = false;
    }
  }

  /**
   * transmettre l'endpoint de l'appareil courant plutôt que de laisser le serveur
   * sélectionner arbitrairement le plus récent — sinon un utilisateur abonné sur plusieurs
   * appareils cliquant "Test" depuis l'un d'eux pouvait recevoir la notification sur un autre.
   */
  async function testerPush() {
    testEnCours.value = true;
    try {
      let endpoint = null;
      if (swRegistration) {
        const abonnement = await swRegistration.pushManager.getSubscription();
        endpoint = abonnement?.endpoint ?? null;
      }
      const rep = await appelApi("/api/push/tester", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ endpoint }),
        signal: signal,
      });
      if (rep.ok) {
        afficherToast("Notification de test envoyée.", "succes");
      } else {
        const corps = await lireJson(rep);
        afficherToast(corps.erreur || "L'envoi n'a pas abouti.", "erreur");
      }
      await chargerAbonnements();
      await apresRetrait();
    } catch (_) {
      afficherToast(
        "Impossible d'envoyer la notification de test. Vérifiez votre connexion et réessayez.",
        "erreur",
      );
    } finally {
      testEnCours.value = false;
    }
  }

  async function desabonnerCetAppareil() {
    pushEnCours.value = true;
    try {
      const abonnement = await swRegistration?.pushManager.getSubscription();
      if (abonnement) {
        const rep = await appelApi("/api/push", {
          method: "DELETE",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ endpoint: abonnement.endpoint }),
          signal: signal,
        });
        if (!rep.ok) throw new Error();
        await abonnement.unsubscribe();
      }
      endpointNavigateur.value = null;
      document.cookie = "push_opt_in=; path=/; max-age=0; SameSite=Strict";
      await chargerAbonnements();
      await apresRetrait();
      afficherToast("Cet appareil est désabonné.", "succes");
    } catch (_) {
      afficherToast(
        "Impossible de désactiver les notifications push sur cet appareil.",
        "erreur",
      );
    } finally {
      pushEnCours.value = false;
    }
  }

  async function revoquerAppareil(abonnement) {
    try {
      const rep = await appelApi("/api/push", {
        method: "DELETE",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ endpoint: abonnement.endpoint }),
        signal: signal,
      });
      if (!rep.ok) {
        afficherToast("Impossible de révoquer cet appareil.", "erreur");
        return;
      }
      if (abonnement.endpoint === endpointNavigateur.value) {
        const local = await swRegistration?.pushManager.getSubscription();
        await local?.unsubscribe();
        endpointNavigateur.value = null;
      }
      await chargerAbonnements();
      afficherToast("Appareil révoqué.", "succes");
      await apresRetrait();
    } catch (e) {
      if (e.name === "AbortError") return;
      afficherToast(
        "Impossible de révoquer l'appareil. Vérifiez votre connexion et réessayez.",
        "erreur",
      );
    }
  }

  return {
    pushSupporte,
    vapidDisponible,
    pushPermission,
    endpointNavigateur,
    abonnements,
    nbAppareilsAbonnes,
    pushAbonne,
    pushNonEnregistre,
    messagePush,
    pushEnCours,
    testEnCours,
    chargerAbonnements,
    initialiserPush,
    abonnerPush,
    testerPush,
    desabonnerCetAppareil,
    revoquerAppareil,
  };
}
