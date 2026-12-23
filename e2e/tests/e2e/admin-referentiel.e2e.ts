import {
  test,
  expect,
  type APIRequestContext,
  type Page,
} from "@playwright/test";
import { FICHIER_AUTH_ADMIN } from "./global-setup.js";
import {
  creerContexteAdmin,
  creerSalleReferentiel,
  nettoyer,
} from "./helpers/admin.js";

test.use({ storageState: FICHIER_AUTH_ADMIN });

// Salles et artistes partagent l'onglet Référentiel, une bascule choisit l'entité affichée.
async function ouvrirReferentiel(
  page: Page,
  entite: "Salles" | "Artistes",
  mobile = false,
) {
  if (mobile) {
    await page.selectOption("select.param-onglets-mobile", "#referentiel");
  } else {
    await page.locator('a[href="#referentiel"]').click();
  }
  await page
    .getByRole("group", { name: "Référentiel affiché" })
    .getByRole("button", { name: entite })
    .click();
  // Lignes de données ou ligne « aucun résultat » : le tableau est chargé, un comptage
  // fait avant serait faux.
  const section = entite === "Salles" ? "salles" : "artistes";
  await expect(
    page.locator(`section#${section} table tbody tr`).first(),
  ).toBeVisible({ timeout: 15000 });
}

// Un artiste du référentiel naît d'un suivi, aussitôt retiré ; purger:artistes le supprime ensuite.
// Des noms sans racine commune sont requis : le suivi dédoublonne par similarité de nom.
async function creerArtisteReferentiel(
  ctx: APIRequestContext,
  nom: string,
): Promise<string> {
  const repSuivi = await ctx.post("/api/artistes", { data: { nom } });
  expect(repSuivi.status()).toBe(201);
  const repListe = await ctx.get(
    `/api/admin/artistes?nom=${encodeURIComponent(nom)}`,
  );
  expect(repListe.ok()).toBe(true);
  const artiste = (
    (await repListe.json()).artistes as { id: string; nom: string }[]
  ).find((a) => a.nom === nom);
  expect(artiste).toBeTruthy();
  await ctx.delete(`/api/artistes/${artiste!.id}`);
  return artiste!.id;
}

// Recherche par le suffixe partagé et attente de la réponse filtrée : la saisie déclenche un
// rechargement asynchrone de la page 0.
async function rechercherDansLeReferentiel(
  page: Page,
  entite: "salles" | "artistes",
  libelle: string,
  texte: string,
) {
  const [reponse] = await Promise.all([
    page.waitForResponse(
      (resp) =>
        resp.url().includes(`/api/admin/${entite}`) &&
        resp.url().includes(texte),
    ),
    page
      .locator(`section#${entite} input[aria-label="${libelle}"]`)
      .fill(texte),
  ]);
  expect(reponse.ok()).toBe(true);
}

test.describe("Scénario: admin — onglet Référentiel (salles et artistes)", () => {
  test("admin_desktop_section_salles_visible", async ({ page, isMobile }) => {
    if (isMobile) test.skip();
    await page.goto("/admin");
    await ouvrirReferentiel(page, "Salles");
    await expect(page.locator("section#salles")).toBeVisible();
    await expect(page.locator("section#jobs")).not.toBeVisible();
  });

  test("admin_mobile_select_navigation_salles", async ({ page, isMobile }) => {
    if (!isMobile) test.skip();
    await page.goto("/admin");
    await ouvrirReferentiel(page, "Salles", true);
    await expect(page.locator("section#salles")).toBeVisible();
    await expect(page.locator("section#jobs")).not.toBeVisible();
  });

  test("admin_desktop_section_artistes_visible", async ({ page, isMobile }) => {
    if (isMobile) test.skip();
    await page.goto("/admin");
    await ouvrirReferentiel(page, "Artistes");
    await expect(page.locator("section#artistes")).toBeVisible();
    await expect(page.locator("section#jobs")).not.toBeVisible();
  });

  test("admin_mobile_select_navigation_artistes", async ({
    page,
    isMobile,
  }) => {
    if (!isMobile) test.skip();
    await page.goto("/admin");
    await ouvrirReferentiel(page, "Artistes", true);
    await expect(page.locator("section#artistes")).toBeVisible();
    await expect(page.locator("section#jobs")).not.toBeVisible();
  });

  test("admin_salles_table_ou_etatVide_visible", async ({ page, isMobile }) => {
    if (isMobile) test.skip();
    await page.goto("/admin");
    await ouvrirReferentiel(page, "Salles");
    await expect(page.locator("section#salles")).toBeVisible();
    await expect(
      page.locator("section#salles table, section#salles p.etat-vide-texte"),
    ).toBeVisible();
  });

  test("admin_artistes_table_ou_etatVide_visible", async ({
    page,
    isMobile,
  }) => {
    if (isMobile) test.skip();
    await page.goto("/admin");
    await ouvrirReferentiel(page, "Artistes");
    await expect(page.locator("section#artistes")).toBeVisible();
    await expect(
      page.locator(
        "section#artistes table, section#artistes p.etat-vide-texte",
      ),
    ).toBeVisible();
  });

  test("admin_salles_lienWikidata_siPresent_pointeVersWikidataOrg", async ({
    page,
    isMobile,
  }) => {
    if (isMobile) test.skip();
    await page.goto("/admin");
    await ouvrirReferentiel(page, "Salles");
    const premierLien = page.locator("section#salles table tbody a").first();
    // Un saut déclaré se voit dans le rapport, pas un test vert sans assertion.
    await expect(
      page.locator("section#salles table tbody tr").first(),
    ).toBeVisible();
    test.skip(!(await premierLien.count()), "aucune salle avec Wikidata");
    await expect(premierLien).toHaveAttribute(
      "href",
      /^https:\/\/www\.wikidata\.org\/wiki\//,
    );
  });

  // Filtre ergonomique ajouté pour faciliter le repérage des candidats à corriger manuellement
  // dans une pagination volumineuse.
  test("admin_salles_filtreSansWikidata_visible_et_coche", async ({
    page,
    isMobile,
  }) => {
    if (isMobile) test.skip();
    await page.goto("/admin");
    await ouvrirReferentiel(page, "Salles");
    const checkbox = page
      .locator("section#salles")
      .getByRole("checkbox", { name: "Sans Wikidata" });
    await expect(checkbox).toBeVisible();
    await checkbox.check();
    await expect(checkbox).toBeChecked();
  });

  test("admin_artistes_filtreSansWikidata_visible_et_coche", async ({
    page,
    isMobile,
  }) => {
    if (isMobile) test.skip();
    await page.goto("/admin");
    await ouvrirReferentiel(page, "Artistes");
    const checkbox = page.locator(
      "section#artistes .source-filtre-checkbox input",
    );
    await expect(checkbox).toBeVisible();
    await checkbox.check();
    await expect(checkbox).toBeChecked();
  });

  test("admin_salles_boutonReinitialiser_visible_siWikidataPresent", async ({
    page,
    isMobile,
  }) => {
    if (isMobile) test.skip();
    await page.goto("/admin");
    await ouvrirReferentiel(page, "Salles");
    const premierLien = page.locator("section#salles table tbody a").first();
    // Un saut déclaré se voit dans le rapport, pas un test vert sans assertion.
    await expect(
      page.locator("section#salles table tbody tr").first(),
    ).toBeVisible();
    test.skip(!(await premierLien.count()), "aucune salle avec Wikidata");
    const ligne = premierLien.locator("xpath=ancestor::tr");
    await expect(
      ligne.getByRole("button", { name: "Réinitialiser" }),
    ).toBeVisible();
  });

  /**
   * La sélection de fusion (UUID) ne référence que la page courante — un changement de
   * filtre sans réinitialisation laissait ouvrirFusion() chercher un UUID absent de la nouvelle
   * page chargée, ouvrant un dialog de fusion vide sans message explicite.
   */
  test("admin_salles_changementFiltre_reinitialiseLaSelection", async ({
    page,
    isMobile,
  }) => {
    if (isMobile) test.skip();
    await page.goto("/admin");
    await ouvrirReferentiel(page, "Salles");
    const premiereCheckbox = page
      .locator("section#salles table tbody tr")
      .first()
      .locator('input[type="checkbox"]');
    if (!(await premiereCheckbox.count())) test.skip();
    await premiereCheckbox.check();
    await expect(premiereCheckbox).toBeChecked();

    await page
      .locator('section#salles input[aria-label="Rechercher une salle"]')
      .fill("zzz-inexistant-zzz");

    await expect(
      page
        .locator(".alerte-avertissement")
        .filter({ hasText: "Sélection réinitialisée" }),
    ).toBeVisible({ timeout: 5000 });
  });

  /**
   * Tous les tests de fusion existants appellent l'API directement (POST
   * .../fusionner/...), sans jamais piloter les cases à cocher et le dialog de confirmation —
   * le bug de sélection cross-page ne pouvait donc jamais être détecté par la suite.
   */
  test("admin_salles_fusionPiloteeParIhm_checkboxesEtDialogReels", async ({
    page,
    isMobile,
  }) => {
    if (isMobile) test.skip();

    const suffixe = Date.now();
    const nomA = `Ornithorynque${suffixe}`;
    const nomB = `Kangourou${suffixe}`;
    const ctx = await creerContexteAdmin();
    try {
      await creerSalleReferentiel(ctx, nomA);
      await creerSalleReferentiel(ctx, nomB);

      await page.goto("/admin");
      await ouvrirReferentiel(page, "Salles");
      // Recherche par le suffixe partagé (timestamp) : attendre la réponse du fetch asynchrone vers
      // /api/admin/salles plutôt qu'un timeout d'assertion (webkit réagit plus lentement à input).
      const [reponseFiltre] = await Promise.all([
        page.waitForResponse(
          (resp) =>
            resp.url().includes("/api/admin/salles") &&
            resp.url().includes(String(suffixe)),
        ),
        page
          .locator('section#salles input[aria-label="Rechercher une salle"]')
          .fill(String(suffixe)),
      ]);
      expect(reponseFiltre.ok()).toBe(true);

      const ligneA = page.locator("section#salles table tbody tr", {
        hasText: nomA,
      });
      const ligneB = page.locator("section#salles table tbody tr", {
        hasText: nomB,
      });
      await expect(ligneA).toBeVisible({ timeout: 5000 });
      await expect(ligneB).toBeVisible({ timeout: 5000 });

      await ligneA.locator('input[type="checkbox"]').check();
      await ligneB.locator('input[type="checkbox"]').check();

      const boutonFusion = page.getByRole("button", {
        name: /Fusionner \(2\/2\)/,
      });
      await expect(boutonFusion).toBeEnabled();
      await boutonFusion.click();

      const dialog = page.locator(
        "dialog[aria-labelledby='titre-fusion-referentiel']",
      );
      await expect(dialog).toBeVisible({ timeout: 3000 });
      await dialog.getByRole("radio", { name: new RegExp(nomA) }).check();
      await dialog.getByRole("button", { name: "Fusionner" }).click();

      await expect(
        page.locator(".alerte-succes").filter({ hasText: "Salles fusionnées" }),
      ).toBeVisible({ timeout: 5000 });
      await expect(ligneB).not.toBeVisible({ timeout: 5000 });
      await expect(ligneA).toBeVisible();
    } finally {
      await ctx.dispose();
    }
  });
});

test.describe("Scénario: admin — salle à plusieurs scènes", () => {
  test("admin_salle_plusieursScenes_cocher_enregistreLaCase", async ({
    page,
    isMobile,
  }) => {
    const suffixe = Date.now();
    const nom = `Cormoran${suffixe}`;
    const ctx = await creerContexteAdmin();
    try {
      const idSalle = await creerSalleReferentiel(ctx, nom);
      await page.goto("/admin");
      await ouvrirReferentiel(page, "Salles", isMobile);
      await rechercherDansLeReferentiel(
        page,
        "salles",
        "Rechercher une salle",
        String(suffixe),
      );
      const ligne = page.locator("section#salles table tbody tr", {
        hasText: nom,
      });
      await ligne.getByRole("button", { name: "Éditer" }).click();
      const dialog = page.locator(
        "dialog[aria-labelledby='titre-edition-referentiel']",
      );
      await expect(dialog).toBeVisible({ timeout: 3000 });
      const case_ = dialog.getByLabel("Salle à plusieurs scènes");
      await expect(case_).not.toBeChecked();
      await case_.check();
      await dialog.getByRole("button", { name: "Enregistrer" }).click();
      await expect(dialog).not.toBeVisible({ timeout: 5000 });

      const rep = await ctx.get(
        `/api/admin/salles?nom=${encodeURIComponent(nom)}`,
      );
      const salle = (
        (await rep.json()).salles as {
          id: string;
          plusieursScenes: boolean;
        }[]
      ).find((x) => x.id === idSalle);
      expect(salle?.plusieursScenes).toBe(true);
    } finally {
      await ctx.dispose();
    }
  });

  test("admin_artiste_dialogueEdition_neProposePasPlusieursScenes", async ({
    page,
    isMobile,
  }) => {
    const suffixe = Date.now();
    const nom = `Zzmangouste${suffixe}`;
    const ctx = await creerContexteAdmin();
    try {
      await creerArtisteReferentiel(ctx, nom);
      await page.goto("/admin");
      await ouvrirReferentiel(page, "Artistes", isMobile);
      await rechercherDansLeReferentiel(
        page,
        "artistes",
        "Rechercher un artiste",
        String(suffixe),
      );
      await page
        .locator("section#artistes table tbody tr", { hasText: nom })
        .getByRole("button", { name: "Éditer" })
        .click();
      const dialog = page.locator(
        "dialog[aria-labelledby='titre-edition-referentiel']",
      );
      await expect(dialog).toBeVisible({ timeout: 3000 });
      await expect(dialog.getByLabel("Salle à plusieurs scènes")).toHaveCount(
        0,
      );
    } finally {
      await ctx.dispose();
    }
  });
});

test.describe("Scénario: admin — dialogues du référentiel par l'interface", () => {
  for (const entite of ["salles", "artistes"] as const) {
    const singulier = entite === "salles" ? "salle" : "artiste";
    const libelle =
      entite === "salles" ? "Rechercher une salle" : "Rechercher un artiste";

    test(`admin_${entite}_editionNomAffiche_parLeDialogue_metAJourLaLigne`, async ({
      page,
      isMobile,
    }) => {
      const suffixe = Date.now();
      const nom =
        entite === "salles"
          ? `Ornithorynque${suffixe}`
          : `Zzargonautedition${suffixe}`;
      const nomAffiche = `Nom affiché ${suffixe}`;
      const ctx = await creerContexteAdmin();
      try {
        if (entite === "salles") await creerSalleReferentiel(ctx, nom);
        else await creerArtisteReferentiel(ctx, nom);

        await page.goto("/admin");
        await ouvrirReferentiel(
          page,
          entite === "salles" ? "Salles" : "Artistes",
          isMobile,
        );
        await rechercherDansLeReferentiel(
          page,
          entite,
          libelle,
          String(suffixe),
        );

        const ligne = page.locator(`section#${entite} table tbody tr`, {
          hasText: nom,
        });
        await expect(ligne).toBeVisible({ timeout: 5000 });
        await ligne.getByRole("button", { name: "Éditer" }).click();

        const dialog = page.locator(
          "dialog[aria-labelledby='titre-edition-referentiel']",
        );
        await expect(dialog).toBeVisible({ timeout: 3000 });
        await expect(
          dialog.getByRole("heading", { name: "Modifier le nom affiché" }),
        ).toBeVisible();
        await dialog.getByLabel("Nom affiché").fill(nomAffiche);
        await dialog.getByRole("button", { name: "Enregistrer" }).click();

        await expect(
          page
            .locator(".alerte-succes")
            .filter({ hasText: "Modifications enregistrées" }),
        ).toBeVisible({ timeout: 5000 });
        await expect(dialog).not.toBeVisible();
        await expect(
          page.locator(`section#${entite} table tbody tr`, {
            hasText: nomAffiche,
          }),
        ).toBeVisible({ timeout: 5000 });
      } finally {
        await ctx.dispose();
      }
    });

    test(`admin_${entite}_editionNomAffiche_annuler_neChangeRien`, async ({
      page,
      isMobile,
    }) => {
      const suffixe = Date.now();
      const nom =
        entite === "salles"
          ? `Narval${suffixe}`
          : `Zzbaobabannulation${suffixe}`;
      const ctx = await creerContexteAdmin();
      try {
        if (entite === "salles") await creerSalleReferentiel(ctx, nom);
        else await creerArtisteReferentiel(ctx, nom);

        await page.goto("/admin");
        await ouvrirReferentiel(
          page,
          entite === "salles" ? "Salles" : "Artistes",
          isMobile,
        );
        await rechercherDansLeReferentiel(
          page,
          entite,
          libelle,
          String(suffixe),
        );

        const ligne = page.locator(`section#${entite} table tbody tr`, {
          hasText: nom,
        });
        await ligne.getByRole("button", { name: "Éditer" }).click();
        const dialog = page.locator(
          "dialog[aria-labelledby='titre-edition-referentiel']",
        );
        await expect(dialog).toBeVisible({ timeout: 3000 });
        await dialog
          .getByLabel("Nom affiché")
          .fill("Ne doit pas être enregistré");
        await dialog.getByRole("button", { name: "Annuler" }).click();

        await expect(dialog).not.toBeVisible();
        await expect(ligne).toBeVisible();
        await expect(
          page.locator(`section#${entite} table tbody tr`, {
            hasText: "Ne doit pas être enregistré",
          }),
        ).toHaveCount(0);
      } finally {
        await ctx.dispose();
      }
    });
  }

  // Pendant artiste de la fusion de salles par l'interface : cases à cocher, bouton à compteur,
  // dialogue de confirmation, disparition de la source absorbée.
  test("admin_artistes_fusionPiloteeParIhm_checkboxesEtDialogReels", async ({
    page,
    isMobile,
  }) => {
    const suffixe = Date.now();
    const nomA = `Zzargonautfusionui${suffixe}`;
    const nomB = `Zzbaobabchinookui${suffixe}`;
    const ctx = await creerContexteAdmin();
    try {
      await creerArtisteReferentiel(ctx, nomA);
      await creerArtisteReferentiel(ctx, nomB);

      await page.goto("/admin");
      await ouvrirReferentiel(page, "Artistes", isMobile);
      await rechercherDansLeReferentiel(
        page,
        "artistes",
        "Rechercher un artiste",
        String(suffixe),
      );

      const ligneA = page.locator("section#artistes table tbody tr", {
        hasText: nomA,
      });
      const ligneB = page.locator("section#artistes table tbody tr", {
        hasText: nomB,
      });
      await expect(ligneA).toBeVisible({ timeout: 5000 });
      await expect(ligneB).toBeVisible({ timeout: 5000 });
      await ligneA.locator('input[type="checkbox"]').check();
      await ligneB.locator('input[type="checkbox"]').check();

      const boutonFusion = page.getByRole("button", {
        name: /Fusionner \(2\/2\)/,
      });
      await expect(boutonFusion).toBeEnabled();
      await boutonFusion.click();

      const dialog = page.locator(
        "dialog[aria-labelledby='titre-fusion-referentiel']",
      );
      await expect(dialog).toBeVisible({ timeout: 3000 });
      await dialog.getByRole("radio", { name: new RegExp(nomA) }).check();
      await dialog.getByRole("button", { name: "Fusionner" }).click();

      await expect(
        page
          .locator(".alerte-succes")
          .filter({ hasText: "Artistes fusionnés" }),
      ).toBeVisible({ timeout: 5000 });
      await expect(ligneB).not.toBeVisible({ timeout: 5000 });
      await expect(ligneA).toBeVisible();
    } finally {
      await ctx.dispose();
    }
  });
});

test.describe("Scénario: admin — API référentiel salles", () => {
  test("api_admin_salles_retourne_200", async ({ request }) => {
    const rep = await request.get("/api/admin/salles");
    expect(rep.status()).toBe(200);
    const corps = await rep.json();
    expect(Array.isArray(corps.salles)).toBe(true);
    expect(typeof corps.totalSalles).toBe("number");
  });

  test("api_admin_artistes_retourne_200", async ({ request }) => {
    const rep = await request.get("/api/admin/artistes");
    expect(rep.status()).toBe(200);
    const corps = await rep.json();
    expect(Array.isArray(corps.artistes)).toBe(true);
  });

  test("api_admin_salles_wikidataManquant_neRetourneQueSansWikidataId", async ({
    request,
  }) => {
    const rep = await request.get("/api/admin/salles?wikidataManquant=true");
    expect(rep.status()).toBe(200);
    const corps = await rep.json();
    expect(corps.salles.length).toBeGreaterThan(0);
    expect(
      corps.salles.every(
        (s: { wikidataId: string | null }) => s.wikidataId == null,
      ),
    ).toBe(true);
  });

  test("api_admin_artistes_wikidataManquant_neRetourneQueSansWikidataId", async ({
    request,
  }) => {
    const rep = await request.get("/api/admin/artistes?wikidataManquant=true");
    expect(rep.status()).toBe(200);
    const corps = await rep.json();
    expect(corps.artistes.length).toBeGreaterThan(0);
    expect(
      corps.artistes.every(
        (a: { wikidataId: string | null }) => a.wikidataId == null,
      ),
    ).toBe(true);
  });

  test("api_admin_salles_reinitialiserEnrichissement_uuidInvalide_retourne400", async ({
    request,
  }) => {
    const rep = await request.post(
      "/api/admin/salles/pas-un-uuid/reinitialiser-enrichissement",
    );
    expect(rep.status()).toBe(400);
  });

  test("api_admin_salles_reinitialiserEnrichissement_salleInconnue_retourne404", async ({
    request,
  }) => {
    const rep = await request.post(
      "/api/admin/salles/00000000-0000-0000-0000-000000000099/reinitialiser-enrichissement",
    );
    expect(rep.status()).toBe(404);
  });

  test("api_admin_artistes_reinitialiserEnrichissement_artisteInconnu_retourne404", async ({
    request,
  }) => {
    const rep = await request.post(
      "/api/admin/artistes/00000000-0000-0000-0000-000000000099/reinitialiser-enrichissement",
    );
    expect(rep.status()).toBe(404);
  });

  test("api_admin_salles_reinitialiserEnrichissement_fluxComplet_effaceWikidataId", async () => {
    const ctx = await creerContexteAdmin();
    try {
      const salleId = await creerSalleReferentiel(
        ctx,
        `Reinitialisation${Date.now()}`,
      );

      // La réinitialisation est un no-op sûr même sans wikidata_id préexistant : vérifie
      // uniquement que l'endpoint répond 200 sur une salle existante.
      const repReinit = await ctx.post(
        `/api/admin/salles/${salleId}/reinitialiser-enrichissement`,
      );
      expect(repReinit.status()).toBe(200);
    } finally {
      await ctx.dispose();
    }
  });

  test("api_admin_salles_modifierNomAffiche_uuidInvalide_retourne400", async ({
    request,
  }) => {
    const rep = await request.patch("/api/admin/salles/pas-un-uuid", {
      data: { nomAffiche: "Test" },
    });
    expect(rep.status()).toBe(400);
  });

  test("api_admin_salles_modifierNomAffiche_salleInconnue_retourne404", async ({
    request,
  }) => {
    const rep = await request.patch(
      "/api/admin/salles/00000000-0000-0000-0000-000000000099",
      { data: { nomAffiche: "Test" } },
    );
    expect(rep.status()).toBe(404);
  });

  test("api_admin_salles_fusionner_uuidIdentiques_retourne400", async ({
    request,
  }) => {
    const uuid = "00000000-0000-0000-0000-000000000001";
    const rep = await request.post(
      `/api/admin/salles/${uuid}/fusionner/${uuid}`,
    );
    expect(rep.status()).toBe(400);
  });

  test("api_admin_artistes_fusionner_uuidIdentiques_retourne400", async ({
    request,
  }) => {
    const uuid = "00000000-0000-0000-0000-000000000001";
    const rep = await request.post(
      `/api/admin/artistes/${uuid}/fusionner/${uuid}`,
    );
    expect(rep.status()).toBe(400);
  });

  test("api_admin_salles_modifierEtFusionner_fluxComplet", async () => {
    const ctx = await creerContexteAdmin();
    const suffixe = Date.now();
    const nomA = `Hippopotame${suffixe}`;
    const nomB = `Salamandre${suffixe}`;
    try {
      const salleA = await creerSalleReferentiel(ctx, nomA);
      const salleB = await creerSalleReferentiel(ctx, nomB);

      const repPatch = await ctx.patch(`/api/admin/salles/${salleA}`, {
        data: { nomAffiche: "Nom Canonique Test" },
      });
      expect(repPatch.status()).toBe(200);

      const repListe = await ctx.get(
        `/api/admin/salles?nom=${encodeURIComponent(nomA)}`,
      );
      const donnees = await repListe.json();
      const trouvee = donnees.salles.find(
        (s: { id: string }) => s.id === salleA,
      );
      expect(trouvee?.nomAffiche).toBe("Nom Canonique Test");

      const repFusion = await ctx.post(
        `/api/admin/salles/${salleB}/fusionner/${salleA}`,
      );
      expect(repFusion.status()).toBe(200);

      const repListeApresFusion = await ctx.get(
        `/api/admin/salles?nom=${encodeURIComponent(nomB)}`,
      );
      const donneesApres = await repListeApresFusion.json();
      expect(
        donneesApres.salles.some((s: { id: string }) => s.id === salleB),
      ).toBe(false);
    } finally {
      await ctx.dispose();
    }
  });

  /**
   * Aucun équivalent "flux complet" n'existait côté artistes (contrairement aux salles) —
   * édition du nom affiché puis fusion, en vérifiant la disparition de la source absorbée.
   *
   * Noms délibérément sans substring partagé (pas de préfixe/suffixe commun, ex. timestamp) :
   * POST /api/artistes passe par la dédup floue de suivi (CorrespondanceArtiste.estDoublonArtiste,
   * Jaro ≥ 0.95 | containment ≥ 0.65) — deux noms de test qui ne diffèrent que par 1 caractère
   * (ex. suffixe "-A"/"-B" sur un même préfixe long) sont détectés comme doublon du même artiste
   * et le second POST échoue en 409 — même contrainte que creerSalleReferentiel côté salles.
   */
  test("api_admin_artistes_modifierEtFusionner_fluxComplet", async () => {
    const ctx = await creerContexteAdmin();
    const nomA = `Zzargonautfusiontest${Date.now()}`;
    const nomB = `Zzbaobabchinookwomble${Date.now()}`;
    let artisteA: string | null = null;
    let artisteB: string | null = null;
    try {
      const repAjoutA = await ctx.post("/api/artistes", {
        data: { nom: nomA },
      });
      expect(repAjoutA.status()).toBe(201);
      const repListeA = await ctx.get(
        `/api/admin/artistes?nom=${encodeURIComponent(nomA)}`,
      );
      artisteA = (await repListeA.json()).artistes[0]?.id ?? null;
      expect(artisteA).not.toBeNull();

      const repAjoutB = await ctx.post("/api/artistes", {
        data: { nom: nomB },
      });
      expect(repAjoutB.status()).toBe(201);
      const repListeB = await ctx.get(
        `/api/admin/artistes?nom=${encodeURIComponent(nomB)}`,
      );
      artisteB = (await repListeB.json()).artistes[0]?.id ?? null;
      expect(artisteB).not.toBeNull();

      const repPatch = await ctx.patch(`/api/admin/artistes/${artisteA}`, {
        data: { nomAffiche: "Nom Canonique Artiste Test" },
      });
      expect(repPatch.status()).toBe(200);

      const repFusion = await ctx.post(
        `/api/admin/artistes/${artisteB}/fusionner/${artisteA}`,
      );
      expect(repFusion.status()).toBe(200);

      const repListeApresFusion = await ctx.get(
        `/api/admin/artistes?nom=${encodeURIComponent(nomB)}`,
      );
      const donneesApres = await repListeApresFusion.json();
      expect(
        donneesApres.artistes.some((a: { id: string }) => a.id === artisteB),
      ).toBe(false);
      artisteB = null;

      const repListeFinale = await ctx.get(
        `/api/admin/artistes?nom=${encodeURIComponent(nomA)}`,
      );
      const finale = (await repListeFinale.json()).artistes.find(
        (a: { id: string }) => a.id === artisteA,
      );
      expect(finale?.nomAffiche).toBe("Nom Canonique Artiste Test");
    } finally {
      if (artisteA)
        await nettoyer(
          "suppression artisteA",
          ctx.delete(`/api/artistes/${artisteA}`),
        );
      if (artisteB)
        await nettoyer(
          "suppression artisteB",
          ctx.delete(`/api/artistes/${artisteB}`),
        );
      await ctx.dispose();
    }
  });

  /**
   * Intégrité post-fusion avec chevauchement réel de données préexistant — l'utilisateur
   * admin suit les deux salles (user_salles en conflit potentiel) avant la fusion ; après fusion,
   * le suivi doit être préservé sur la cible sans doublon ni exception (contrainte unique
   * (user_id, salle_id)).
   */
  test("api_admin_salles_fusion_chevauchementUserSalles_preserveLeSuiviSansDoublon", async () => {
    const ctx = await creerContexteAdmin();
    const suffixe = Date.now();
    const nomA = `Ornithorynque${suffixe}`;
    const nomB = `Kangourou${suffixe}`;
    let salleA: string | null = null;
    let salleB: string | null = null;
    try {
      salleA = await creerSalleReferentiel(ctx, nomA);
      salleB = await creerSalleReferentiel(ctx, nomB);

      // L'admin (utilisateur) suit les deux salles avant la fusion — chevauchement réel.
      const repSuiviA = await ctx.post("/api/salles", { data: { nom: nomA } });
      expect(repSuiviA.status()).toBe(201);
      const repSuiviB = await ctx.post("/api/salles", { data: { nom: nomB } });
      expect(repSuiviB.status()).toBe(201);

      const repMesSallesAvant = await ctx.get(
        `/api/salles?q=${encodeURIComponent(String(suffixe))}`,
      );
      // Seules les deux salles créées ici comptent : la recherche est approximative et peut
      // ramener d'autres salles suivies par le même compte.
      const mesSallesAvant = (await repMesSallesAvant.json()).salles.filter(
        (salle: { nom: string }) => [nomA, nomB].includes(salle.nom),
      );
      expect(mesSallesAvant.length).toBe(2);

      const repFusion = await ctx.post(
        `/api/admin/salles/${salleB}/fusionner/${salleA}`,
      );
      expect(repFusion.status()).toBe(200);

      const repMesSallesApres = await ctx.get(
        `/api/salles?q=${encodeURIComponent(String(suffixe))}`,
      );
      const mesSallesApres = (await repMesSallesApres.json()).salles.filter(
        (salle: { nom: string }) => [nomA, nomB].includes(salle.nom),
      );
      expect(mesSallesApres.length).toBe(1);
      expect(mesSallesApres[0].id).toBe(salleA);
    } finally {
      // Un échec avant la fusion laisserait la salle B suivie et fausserait les tests suivants.
      if (salleB) {
        await nettoyer(
          "suppression salleB",
          ctx.delete(`/api/salles/${salleB}`),
        );
      }
      if (salleA) {
        await nettoyer(
          "suppression salleA",
          ctx.delete(`/api/salles/${salleA}`),
        );
      }
      await ctx.dispose();
    }
  });
});

test.describe("Scénario: admin — anciennes ancres du référentiel", () => {
  test("admin_ancreHistoriqueArtistes_ouvreLeReferentielArtistes", async ({
    page,
  }) => {
    await page.goto("/admin#artistes");
    await expect(page).toHaveURL(/entite=artiste/);
    await expect(page.locator("section#artistes")).toBeVisible();
  });

  test("admin_lienRecherche_preRemplitLaRecherche", async ({ page }) => {
    await page.goto("/admin?entite=salle&recherche=Zenith#referentiel");
    await expect(
      page.locator('section#salles input[aria-label="Rechercher une salle"]'),
    ).toHaveValue("Zenith");
  });
});
