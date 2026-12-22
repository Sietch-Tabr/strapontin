import { createRouter, createWebHistory } from "vue-router";
import {
  sessionRef,
  sessionInitialisee,
  sessionErreurReseau,
} from "../composables/useSession.js";
import { titreOnglet } from "../utils/titrePage.js";
import { scrollBehavior } from "../utils/scrollBehavior.js";
import { redirectionAncreAdmin } from "../utils/ancresAdmin.js";
import { repliSansDroitAdmin } from "../utils/gardeAdmin.js";
import LoginPage from "../pages/auth/LoginPage.vue";
import TotpChallengePage from "../pages/auth/TotpChallengePage.vue";
import ForgotPasswordPage from "../pages/auth/ForgotPasswordPage.vue";
import ForgotUsernamePage from "../pages/auth/ForgotUsernamePage.vue";
import ResetPasswordPage from "../pages/auth/ResetPasswordPage.vue";
import SetupPage from "../pages/auth/SetupPage.vue";

const AccueilPage = () => import("../pages/AccueilPage.vue");
const ArtistesPage = () => import("../pages/ArtistesPage.vue");
const SallesPage = () => import("../pages/SallesPage.vue");
const SpectaclesPage = () => import("../pages/SpectaclesPage.vue");
const DecouvertePage = () => import("../pages/DecouvertePage.vue");
const AidePage = () => import("../pages/AidePage.vue");
const ChangelogPage = () => import("../pages/ChangelogPage.vue");
const ParametresPage = () => import("../pages/ParametresPage.vue");
const ParametresTotpPage = () => import("../pages/ParametresTotpPage.vue");
const AdminPage = () => import("../pages/AdminPage.vue");

const routes = [
  {
    path: "/login",
    component: LoginPage,
    meta: { authPage: true, titre: "Connexion" },
  },
  {
    path: "/auth/totp",
    component: TotpChallengePage,
    meta: { authPage: true, titre: "Code de vérification" },
  },
  {
    path: "/forgot-password",
    component: ForgotPasswordPage,
    meta: { authPage: true, titre: "Mot de passe oublié" },
  },
  {
    path: "/forgot-username",
    component: ForgotUsernamePage,
    meta: { authPage: true, titre: "Identifiant oublié" },
  },
  {
    path: "/reset-password",
    component: ResetPasswordPage,
    meta: { authPage: true, titre: "Nouveau mot de passe" },
  },
  {
    path: "/setup",
    component: SetupPage,
    meta: { authPage: true, titre: "Premier compte administrateur" },
  },
  { path: "/", component: AccueilPage },
  {
    path: "/artistes",
    component: ArtistesPage,
    meta: { titre: "Mes artistes" },
  },
  { path: "/salles", component: SallesPage, meta: { titre: "Mes salles" } },
  {
    path: "/spectacles",
    component: SpectaclesPage,
    meta: { titre: "Mes spectacles" },
  },
  {
    path: "/decouverte",
    component: DecouvertePage,
    meta: { titre: "Découverte" },
  },
  { path: "/aide", component: AidePage, meta: { titre: "Aide" } },
  {
    path: "/changelog",
    component: ChangelogPage,
    meta: { titre: "Nouveautés" },
  },
  {
    path: "/parametres",
    component: ParametresPage,
    meta: { titre: "Paramètres" },
  },
  {
    path: "/parametres/totp",
    component: ParametresTotpPage,
    meta: { titre: "Double authentification" },
  },
  {
    path: "/admin",
    component: AdminPage,
    meta: { admin: true, titre: "Administration" },
  },
  { path: "/:inconnue(.*)*", redirect: "/", meta: { titre: "Accueil" } },
];

const router = createRouter({
  history: createWebHistory(),
  routes,
  scrollBehavior,
});

router.beforeEach((to) => {
  if (to.meta.authPage && sessionRef.value) return "/";
  // /login seulement sur un 401 confirmé : sans réseau la session n'a pas pu être vérifiée
  // et son cookie reste peut-être valide.
  if (
    !to.meta.authPage &&
    sessionInitialisee.value &&
    !sessionRef.value &&
    !sessionErreurReseau.value
  )
    return "/login";
  const repli = repliSansDroitAdmin(to, sessionRef.value);
  if (repli) return repli;
  // Dans la navigation elle-même, avant le chargement de la page : l'onglet visé est
  // déterminé dès l'arrivée, sans seconde navigation.
  return redirectionAncreAdmin(to) ?? true;
});

// Le titre de l'onglet suit la page : navigateur, historique et lecteurs d'écran le lisent.
router.afterEach((to, from) => {
  // Au changement de page, le lecteur d'écran et le clavier repartent du contenu.
  if (from.matched.length && to.path !== from.path) {
    requestAnimationFrame(() =>
      document
        .getElementById("contenu-principal")
        ?.focus({ preventScroll: true }),
    );
  }
  document.title = titreOnglet(to.meta.titre);
});

export default router;
