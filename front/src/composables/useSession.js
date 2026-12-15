import { appelApi, lireJson } from "../utils/api.js";
import { ref, readonly } from "vue";
import { repliSansDroitAdmin } from "../utils/gardeAdmin.js";
import { useRouter, useRoute } from "vue-router";

export const sessionRef = ref(null);
export const sessionInitialisee = ref(false);
/**
 * distingue "jamais confirmé (réseau down)" de "confirmé non authentifié (401)" — sans
 * ça, un redémarrage PWA hors-ligne (shell servi depuis le cache SW, /api/session inatteignable)
 * finissait dans le même état que session.value=null après un vrai 401, et le garde-fou du
 * router ci-dessous redirigeait vers /login alors que le cookie de session reste valide.
 */
export const sessionErreurReseau = ref(false);
const session = sessionRef;
const chargement = ref(false);

export function useSession() {
  const router = useRouter();
  const route = useRoute();

  async function chargerSession() {
    if (chargement.value) return;
    chargement.value = true;
    try {
      const rep = await appelApi("/api/session");
      if (rep.status === 401) {
        session.value = null;
        sessionErreurReseau.value = false;
        if (!route.meta.authPage) {
          router.push("/login");
        }
        return;
      }
      session.value = await lireJson(rep);
      sessionErreurReseau.value = false;
      // Accès direct à /admin avant que la session soit connue : la garde du routeur n'a pas pu
      // trancher.
      const repli = repliSansDroitAdmin(route, session.value);
      if (repli) router.replace(repli);
    } catch (_) {
      // Une exception (réseau coupé, DNS) ne dit rien de la session serveur, contrairement à un 401
      // confirmé : on garde la dernière valeur connue, sans redirection /login ni déconnexion.
      sessionErreurReseau.value = true;
    } finally {
      chargement.value = false;
      sessionInitialisee.value = true;
    }
  }

  // Les concerts « nouveaux » viennent d'être marqués vus : le serveur en compte zéro, inutile de
  // relire toute la session pour le savoir.
  function reinitialiserNouveau() {
    if (session.value) session.value = { ...session.value, nbNouveau: 0 };
  }

  return {
    session: readonly(session),
    chargement: readonly(chargement),
    chargerSession,
    reinitialiserNouveau,
  };
}
