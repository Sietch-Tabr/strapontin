import { test, expect } from "@playwright/test";

// Barre de filtres de « Mes spectacles » et « Découverte » : repli sur mobile et tablette,
// recherche texte validée par son propre bouton.
const PAGES = [
  {
    chemin: "/spectacles",
    formulaire: "#filtres-spectacles",
    api: "/api/spectacles",
  },
  {
    chemin: "/decouverte",
    formulaire: "#filtres-decouverte",
    api: "/api/decouverte",
  },
];

for (const { chemin, formulaire, api } of PAGES) {
  test.describe(`Scénario: filtres ${chemin}`, () => {
    test(`filtres${chemin}_boutonFiltresSurMobile_replieEtDeplieLeFormulaire`, async ({
      page,
    }) => {
      await page.setViewportSize({ width: 390, height: 844 });
      await page.goto(chemin);
      // Un clic pendant le chargement initial peut tomber sur un rendu qui est ensuite refait.
      await expect(page.locator(".etat-chargement")).toHaveCount(0);
      const bouton = page.getByRole("button", { name: /^Filtres/ });
      const form = page.locator(formulaire);

      await expect(bouton).toHaveAttribute("aria-expanded", "false");
      await expect(form).toBeHidden();

      await bouton.click();
      await expect(bouton).toHaveAttribute("aria-expanded", "true");
      await expect(form).toBeVisible();

      await bouton.click();
      await expect(bouton).toHaveAttribute("aria-expanded", "false");
      await expect(form).toBeHidden();
    });

    test(`filtres${chemin}_grandEcran_formulaireToujoursVisibleSansBouton`, async ({
      page,
    }) => {
      await page.setViewportSize({ width: 1280, height: 900 });
      await page.goto(chemin);

      await expect(page.locator(formulaire)).toBeVisible();
      await expect(page.getByRole("button", { name: /^Filtres/ })).toBeHidden();
    });

    test(`filtres${chemin}_rechercheTexte_valideeParLeBoutonRechercher`, async ({
      page,
    }) => {
      await page.setViewportSize({ width: 1280, height: 900 });
      // Un clic pendant le premier rendu des résultats est perdu (Firefox) : attendre la liste.
      const chargee = page.waitForResponse(
        (r) => r.url().includes(api) && r.status() === 200,
      );
      await page.goto(chemin);
      await chargee;
      await expect(page.locator(".page-sous-titre").first()).toBeVisible();
      const recherche = page.locator(`${formulaire} [role="search"]`);

      await expect(
        page.locator(formulaire).getByRole("button", { name: "Filtrer" }),
      ).toHaveCount(0);
      await recherche.getByRole("searchbox").fill("zzz-e2e");
      await recherche.getByRole("button", { name: "Rechercher" }).click();

      await expect(page).toHaveURL(/[?&]q=zzz-e2e/);
    });
  });
}

test.describe("Scénario: barre de filtres — largeur de la recherche", () => {
  test("decouverte_ecran1280_champDeRechercheLisibleSansChevauchement", async ({
    page,
  }) => {
    await page.setViewportSize({ width: 1280, height: 900 });
    await page.goto("/decouverte");
    const champ = await page.locator(".filtres-recherche input").boundingBox();
    const bouton = await page
      .locator(".filtres-recherche button")
      .boundingBox();
    const mois = await page.locator("#filtre-mois-dec").boundingBox();

    expect(champ!.width).toBeGreaterThanOrEqual(160);
    // Le filtre suivant est à droite du bouton, ou passé à la ligne.
    expect(
      mois!.x >= bouton!.x + bouton!.width ||
        mois!.y >= bouton!.y + bouton!.height,
    ).toBe(true);
  });
});
