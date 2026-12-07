import { test, expect, type Page } from "@playwright/test";
import { FICHIER_AUTH_ADMIN } from "./global-setup.js";

// Largeur d'un petit téléphone, imposée à tous les navigateurs : un tableau resté en largeur
// naturelle fait défiler toute la page horizontalement.
test.use({
  storageState: FICHIER_AUTH_ADMIN,
  viewport: { width: 360, height: 740 },
});

async function attendreChargement(page: Page) {
  await expect(page.locator("main")).toBeVisible();
  await expect(page.locator(".etat-chargement")).toHaveCount(0, {
    timeout: 15000,
  });
}

async function largeurExcedentaire(page: Page) {
  return page.evaluate(
    () =>
      document.documentElement.scrollWidth -
      document.documentElement.clientWidth,
  );
}

test.describe("Scénario: aucun débordement horizontal sur mobile", () => {
  for (const chemin of [
    "/",
    "/spectacles",
    "/decouverte",
    "/artistes",
    "/salles",
  ]) {
    test(`page_${chemin}_tientDansLaLargeur`, async ({ page }) => {
      await page.goto(chemin);
      await attendreChargement(page);
      expect(await largeurExcedentaire(page)).toBeLessThanOrEqual(0);
    });
  }

  test("barreDuBas_libellesSurUneSeuleLigneEtNomAccessibleComplet", async ({
    page,
  }) => {
    await page.goto("/");
    await attendreChargement(page);

    const lien = page.locator("#nav-bas a[href='/spectacles']");
    await expect(lien).toHaveText("Spectacles");
    await expect(
      page.locator("#nav-bas").getByRole("link", { name: "Mes spectacles" }),
    ).toHaveCount(1);
    for (const element of await page
      .locator("#nav-bas a > span:last-child")
      .all()) {
      const lignes = await element.evaluate((noeud) => {
        const style = getComputedStyle(noeud);
        // « normal » n'est pas un nombre : repli sur 1,2 fois la taille de police.
        const hauteurLigne =
          parseFloat(style.lineHeight) || parseFloat(style.fontSize) * 1.2;
        return noeud.getBoundingClientRect().height / hauteurLigne;
      });
      expect(lignes).toBeLessThan(1.5);
    }
  });

  for (const onglet of [
    "#jobs",
    "#a-traiter",
    "#sources",
    "#logs",
    "#configuration",
    "#communication",
    "#utilisateurs",
  ]) {
    test(`admin_${onglet}_tientDansLaLargeur`, async ({ page }) => {
      await page.goto(`/admin${onglet}`);
      await attendreChargement(page);
      expect(await largeurExcedentaire(page)).toBeLessThanOrEqual(0);
    });
  }

  for (const entite of ["salle", "artiste"]) {
    test(`admin_referentiel_${entite}_tientDansLaLargeur`, async ({ page }) => {
      await page.goto(`/admin?entite=${entite}#referentiel`);
      await attendreChargement(page);
      expect(await largeurExcedentaire(page)).toBeLessThanOrEqual(0);
    });
  }

  test("admin_referentielSalles_dialogueLieuEventim_tientDansLaLargeur", async ({
    page,
  }) => {
    await page.goto("/admin?entite=salle#referentiel");
    await attendreChargement(page);
    // Le tableau est reconstruit à la fin des requêtes de la page : un clic avant tombe sur un
    // bouton qui disparaît, on recommence jusqu'à l'ouverture du dialogue.
    await expect(async () => {
      await page
        .getByRole("button", { name: "Lieu Eventim" })
        .first()
        .click({ timeout: 2000 });
      await expect(page.getByRole("dialog")).toBeVisible({ timeout: 2000 });
    }).toPass();
    expect(await largeurExcedentaire(page)).toBeLessThanOrEqual(0);
  });
});
