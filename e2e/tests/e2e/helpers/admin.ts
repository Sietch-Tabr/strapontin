import {
  request as playwrightRequest,
  expect,
  type APIRequestContext,
  type APIResponse,
  type Browser,
  type BrowserContext,
  type Page,
} from "@playwright/test";
import { FICHIER_AUTH_ADMIN } from "../global-setup.js";

// Le pattern `playwrightRequest.newContext({ baseURL, storageState: FICHIER_AUTH_ADMIN })`
// était dupliqué une dizaine de fois entre admin.e2e.ts et admin-referentiel.e2e.ts.

export const BASE_URL =
  process.env["E2E_BASE_URL"] ?? "http://192.168.20.78:8080";

export async function creerContexteAdmin(): Promise<APIRequestContext> {
  return playwrightRequest.newContext({
    baseURL: BASE_URL,
    storageState: FICHIER_AUTH_ADMIN,
  });
}

/**
 * Aucune API ne crée une salle hors suivi : la salle est créée en la suivant, puis désuivie
 * (le référentiel la conserve ; purger:salles la supprime ensuite, sans concert ni suivi).
 * Des noms sans racine commune sont requis : le suivi dédoublonne par similarité de nom.
 */
export async function creerSalleReferentiel(
  ctx: APIRequestContext,
  nom: string,
): Promise<string> {
  const repSuivi = await ctx.post("/api/salles", { data: { nom } });
  expect(repSuivi.status()).toBe(201);
  const repListe = await ctx.get(
    `/api/admin/salles?nom=${encodeURIComponent(nom)}`,
  );
  expect(repListe.ok()).toBe(true);
  const salle = (
    (await repListe.json()).salles as { id: string; nom: string }[]
  ).find((s) => s.nom === nom);
  expect(salle).toBeTruthy();
  await ctx.delete(`/api/salles/${salle!.id}`);
  return salle!.id;
}

/** Preuve d'identité exigée avant toute action sensible sur un compte. */
export const PREUVE_ADMIN = {
  motDePasse: process.env["E2E_ADMIN_MOT_DE_PASSE"] ?? "e2e-admin-2026",
};

/** Répond au dialogue qui suit la confirmation d'une action sensible. */
export async function confirmerIdentiteAdmin(page: Page): Promise<void> {
  const dialogue = page.locator("dialog#dialog-identite-admin");
  await expect(dialogue).toBeVisible();
  await dialogue
    .locator("#identite-admin-mot-de-passe")
    .fill(PREUVE_ADMIN.motDePasse);
  await dialogue.locator("#dialog-identite-admin-confirmer").click();
}

export async function supprimerUtilisateurParEmail(
  email: string,
): Promise<void> {
  const ctx = await creerContexteAdmin();
  try {
    // GET /api/admin/utilisateurs est paginé (50 par page, par date de création) : un compte tout
    // juste créé est en dernière page, d'où le parcours jusqu'à trouver l'email.
    for (let page = 0; ; page++) {
      const reps = await ctx.get(`/api/admin/utilisateurs?page=${page}`);
      if (!reps.ok()) return;
      const { utilisateurs, totalPages } = await reps.json();
      const cible = (utilisateurs as { id: string; email: string }[]).find(
        (u) => u.email === email,
      );
      if (cible) {
        await ctx.delete(`/api/admin/utilisateurs/${cible.id}`, {
          data: PREUVE_ADMIN,
        });
        return;
      }
      if (page >= (totalPages ?? 1) - 1) return;
    }
  } finally {
    await ctx.dispose();
  }
}

export async function naviguerVersUtilisateurs(
  page: Page,
  isMobile: boolean,
): Promise<void> {
  if (isMobile) {
    await page.selectOption("select.param-onglets-mobile", "#utilisateurs");
  } else {
    await page.locator('a[href="#utilisateurs"]').click();
  }
  await expect(page.locator("section#utilisateurs")).toBeVisible();
}

/**
 * Crée un compte invité, l'active par le lien de réinitialisation (qui connecte la session) et
 * rend la page authentifiée de ce compte jetable : état connu, indépendant de e2euser. Le lien
 * n'est rendu que si l'envoi d'email n'est pas configuré (cas du dev) ; son absence fait échouer.
 */
/** Mot de passe fixé à la création d'un compte jetable. */
export const MDP_COMPTE_JETABLE = "TestE2E!2026jetable";

export async function creerCompteJetableEtSeConnecter(
  browser: Browser,
  prefixe: string,
): Promise<{ page: Page; ctx: BrowserContext; email: string }> {
  const email = `${prefixe}-${Date.now()}@test.local`;
  const api = await creerContexteAdmin();
  let lien: string;
  try {
    const rep = await api.post("/api/admin/utilisateurs", { data: { email } });
    expect(rep.ok()).toBe(true);
    lien = (await rep.json()).lienReset as string;
    expect(lien).toBeTruthy();
  } finally {
    await api.dispose();
  }

  const ctx = await browser.newContext({ storageState: undefined });
  const page = await ctx.newPage();
  await page.goto(lien);
  await expect(page.locator('input[name="identifiant"]')).toBeVisible();
  await page.fill(
    'input[name="identifiant"]',
    `${prefixe}${Date.now()}`.slice(0, 30),
  );
  await page.fill('input[name="motDePasse"]', MDP_COMPTE_JETABLE);
  await page.click('button[type="submit"]');
  await page.waitForURL((url) => !url.pathname.startsWith("/reset"));
  // Un compte neuf ouvre la modale d'onboarding, qui rend la page inerte : on la ferme.
  const onboarding = page.locator("dialog#dialog-onboarding");
  await expect(onboarding).toBeVisible();
  await onboarding.locator(".bouton-icone").click();
  await expect(onboarding).not.toBeVisible();
  return { page, ctx, email };
}

/**
 * Nettoyage de fin de test : un échec (panne réseau ou réponse en erreur, hors 404 d'une donnée
 * déjà supprimée) est journalisé sans masquer le résultat du test.
 */
export async function nettoyer(
  libelle: string,
  action: Promise<APIResponse>,
): Promise<void> {
  try {
    const reponse = await action;
    if (!reponse.ok() && reponse.status() !== 404) {
      console.warn(`[e2e nettoyage] ${libelle} : HTTP ${reponse.status()}`);
    }
  } catch (erreur) {
    console.warn(`[e2e nettoyage] ${libelle} : ${(erreur as Error).message}`);
  }
}
