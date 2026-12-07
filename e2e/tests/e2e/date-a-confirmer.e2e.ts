import { test, expect } from "@playwright/test";
import { FICHIER_AUTH_USER } from "./global-setup.js";

test.use({ storageState: FICHIER_AUTH_USER });

// Aucune API ne crée de concert : la liste est interceptée pour contrôler le rendu du badge,
// seul le front est sous test ici (le calcul de la date à confirmer l'est côté Java).
function concert(id: string, dateAConfirmer: boolean) {
  return {
    id,
    artiste: `Artiste ${id}`,
    date: "2027-03-26",
    heure: "20:00",
    salle: "Salle de test",
    ville: "Paris",
    url: "https://example.org/billets",
    classification: "Rock",
    firstSeen: "2026-12-01T10:00:00Z",
    statut: "onsale",
    estNew: false,
    presaleDebut: null,
    presaleNom: null,
    informationNonConfirmee: false,
    dateAConfirmer,
  };
}

test.describe("Scénario: badge « Date à confirmer »", () => {
  test("spectacles_pass_plusieursJours_afficheLeBadgeSeulementSurCeConcert", async ({
    page,
  }) => {
    await page.route("**/api/spectacles?**", async (route) => {
      const reelle = await route.fetch();
      const corps = await reelle.json();
      corps.concerts = [concert("pass", true), concert("simple", false)];
      corps.page = 0;
      corps.totalPages = 1;
      corps.totalConcerts = 2;
      await route.fulfill({ response: reelle, json: corps });
    });
    await page.goto("/spectacles");

    const lignePass = page.locator("tbody tr", { hasText: "Artiste pass" });
    const ligneSimple = page.locator("tbody tr", { hasText: "Artiste simple" });
    await expect(lignePass.getByText("Date à confirmer")).toBeVisible({
      timeout: 15000,
    });
    await expect(ligneSimple.getByText("Date à confirmer")).toHaveCount(0);
  });
});
