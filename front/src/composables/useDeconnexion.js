import { appelApi, purgerCacheHorsLigne } from "../utils/api.js";
import { useToasts } from "./useToasts.js";

// Sans quoi les alertes du compte continueraient d'arriver sur un appareil déconnecté.
async function detacherAppareilPush() {
  let detache = false;
  try {
    const enregistrement = await navigator.serviceWorker?.getRegistration();
    const abonnement = await enregistrement?.pushManager?.getSubscription();
    if (!abonnement) return false;
    detache = true;
    await appelApi("/api/push", {
      method: "DELETE",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        endpoint: abonnement.endpoint,
        deconnexion: true,
      }),
    });
    await abonnement.unsubscribe();
    document.cookie = "push_opt_in=; path=/; max-age=0; SameSite=Strict";
  } catch {
    // La déconnexion reste prioritaire : le serveur retire un abonnement mort au premier envoi.
  }
  return detache;
}

/**
 * Déconnexion partagée entre SidebarNav.vue (desktop) et DrawerNav.vue (mobile) —
 * jusqu'ici dupliquée à l'identique dans les deux fichiers, sans retour utilisateur en cas
 * de coupure réseau (le clic semblait alors ne rien faire).
 */
export function useDeconnexion() {
  const { afficherToast } = useToasts();

  async function deconnecter() {
    let pushDetache = false;
    try {
      pushDetache = await detacherAppareilPush();
      // /api/auth/logout, pas /logout : effacement explicite du cookie SESSION plutôt que le filtre
      // de logout par défaut de Spring Security, non testé.
      const rep = await appelApi("/api/auth/logout", { method: "POST" });
      // 401 : la session n'existe déjà plus. Toute autre erreur la laisse ouverte.
      if (!rep.ok && rep.status !== 401) throw new Error();
      // Déconnecté : aucune donnée de ce compte ne reste lisible sur l'appareil.
      purgerCacheHorsLigne();
      window.location.href = "/login";
    } catch (_) {
      afficherToast(
        "Impossible de vous déconnecter. Vérifiez votre connexion et réessayez." +
          (pushDetache
            ? " Les notifications de cet appareil sont désactivées : réactivez-les dans les paramètres."
            : ""),
        "erreur",
      );
    }
  }

  return { deconnecter };
}
