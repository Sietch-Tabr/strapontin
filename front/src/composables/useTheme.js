import { onMounted } from "vue";
import { appelApi, lireJson } from "../utils/api.js";
import { attributSecure } from "../utils/liens.js";

/**
 * Valeur littérale imposée par la spec CSS media queries ("light"/"dark" uniquement) — jamais
 * traduisible, contrairement aux classes applicatives. Exportée pour rester vérifiable par un test
 * sans monter de composant (cf. useTheme.test.js).
 */
export const MEDIA_QUERY_PREFERENCE_SOMBRE = "(prefers-color-scheme: dark)";

const prefSombre =
  typeof window !== "undefined"
    ? window.matchMedia(MEDIA_QUERY_PREFERENCE_SOMBRE)
    : null;

function appliquerTheme(valeur) {
  const sombre =
    valeur === "sombre" || (valeur === "auto" && !!prefSombre?.matches);
  document.documentElement.classList.toggle("sombre", sombre);
}

function lireThemeCookie() {
  return document.cookie.match(/(?:^|; )theme=([^;]*)/)?.[1] ?? "auto";
}

function enregistrerTheme(valeur) {
  document.cookie =
    "theme=" +
    valeur +
    "; path=/; max-age=" +
    365 * 24 * 3600 +
    "; SameSite=Strict" +
    attributSecure();
  try {
    localStorage.setItem("strapontin-theme", valeur);
  } catch (e) {
    console.error("Échec écriture localStorage theme", e);
  }
  appliquerTheme(valeur);
}

// Un seul écouteur, qui relit le choix à chaque bascule du système.
prefSombre?.addEventListener("change", () => {
  if (lireThemeCookie() === "auto") appliquerTheme("auto");
});

/** Applique sur cet appareil le thème enregistré sur le compte. */
export async function synchroniserTheme() {
  try {
    const rep = await appelApi("/api/user/config", { arrierePlan: true });
    if (!rep.ok) return;
    const { theme } = await lireJson(rep);
    if (theme && theme !== lireThemeCookie()) enregistrerTheme(theme);
  } catch {
    // Hors ligne : le choix gardé sur l'appareil reste appliqué.
  }
}

export function useTheme() {
  onMounted(() => {
    const theme = lireThemeCookie();
    try {
      localStorage.setItem("strapontin-theme", theme);
    } catch (e) {
      console.error("Échec écriture localStorage theme", e);
    }
    appliquerTheme(theme);
  });

  return { enregistrerTheme, lireThemeCookie };
}
