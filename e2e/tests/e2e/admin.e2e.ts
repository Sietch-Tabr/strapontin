import { confirmerIdentiteAdmin } from "./helpers/admin.js";
import { test, expect, request as playwrightRequest } from "@playwright/test";
import { FICHIER_AUTH_ADMIN, FICHIER_AUTH_USER } from "./global-setup.js";
import {
  BASE_URL,
  creerContexteAdmin,
  creerSalleReferentiel,
  supprimerUtilisateurParEmail,
  naviguerVersUtilisateurs,
} from "./helpers/admin.js";

test.use({ storageState: FICHIER_AUTH_ADMIN });

const emailsANettoyer: string[] = [];

test.afterEach(async () => {
  const copies = emailsANettoyer.splice(0);
  for (const email of copies) {
    try {
      await supprimerUtilisateurParEmail(email);
    } catch {
      /* ignore */
    }
  }
});

test.describe("Scénario: admin — sections et contenus", () => {
  test("admin_h1_visible", async ({ page }) => {
    await page.goto("/admin");
    await expect(
      page.getByRole("heading", { name: "Administration", level: 1 }),
    ).toBeVisible();
  });

  test("admin_section_jobs_visible_au_chargement", async ({ page }) => {
    await page.goto("/admin");
    await expect(page.locator("section#jobs")).toBeVisible();
  });

  test("admin_desktop_section_utilisateurs_visible", async ({
    page,
    isMobile,
  }) => {
    if (isMobile) test.skip();
    await page.goto("/admin");
    await page.locator('a[href="#utilisateurs"]').click();
    await expect(page.locator("section#utilisateurs")).toBeVisible();
    await expect(page.locator("section#jobs")).not.toBeVisible();
  });

  test("admin_desktop_section_configuration_visible", async ({
    page,
    isMobile,
  }) => {
    if (isMobile) test.skip();
    await page.goto("/admin");
    await page.locator('a[href="#configuration"]').click();
    await expect(page.locator("section#configuration")).toBeVisible();
    await expect(page.locator("section#jobs")).not.toBeVisible();
  });

  test("admin_desktop_section_logs_visible", async ({ page, isMobile }) => {
    if (isMobile) test.skip();
    await page.goto("/admin");
    await page.locator('a[href="#logs"]').click();
    await expect(page.locator("section#logs")).toBeVisible();
    await expect(page.locator("section#jobs")).not.toBeVisible();
  });

  test("admin_logs_filtresDeNiveauActifs_ontChacunLeurCouleur", async ({
    page,
  }) => {
    await page.goto("/admin#logs");
    const groupe = page.getByRole("group", {
      name: "Filtrer par niveau de log",
    });
    await expect(groupe).toBeVisible();
    const fonds: string[] = [];
    for (const niveau of ["info", "warn", "error"]) {
      const bouton = groupe.getByRole("button", { name: niveau, exact: true });
      if ((await bouton.getAttribute("aria-pressed")) !== "true") {
        await bouton.click();
      }
      await expect(bouton).toHaveAttribute("aria-pressed", "true");
      // La couleur de fond passe par une transition CSS : on attend la valeur finale.
      await expect
        .poll(() =>
          bouton.evaluate((el) => getComputedStyle(el).backgroundColor),
        )
        .not.toBe("rgba(0, 0, 0, 0)");
      fonds.push(
        await bouton.evaluate((el) => getComputedStyle(el).backgroundColor),
      );
    }
    expect(new Set(fonds).size).toBe(3);
    expect(fonds).not.toContain("rgba(0, 0, 0, 0)");
  });

  test("admin_desktop_section_banniere_visible", async ({ page, isMobile }) => {
    if (isMobile) test.skip();
    await page.goto("/admin");
    await page.locator('a[href="#communication"]').click();
    await expect(page.locator("section#communication")).toBeVisible();
    await expect(page.locator("section#jobs")).not.toBeVisible();
  });

  test("admin_desktop_retour_jobs_depuis_logs", async ({ page, isMobile }) => {
    if (isMobile) test.skip();
    await page.goto("/admin");
    await page.locator('a[href="#logs"]').click();
    await page.locator('a[href="#jobs"]').click();
    await expect(page.locator("section#jobs")).toBeVisible();
    await expect(page.locator("section#logs")).not.toBeVisible();
  });

  test("admin_mobile_select_navigation_logs", async ({ page, isMobile }) => {
    if (!isMobile) test.skip();
    await page.goto("/admin");
    await page.selectOption("select.param-onglets-mobile", "#logs");
    await expect(page.locator("section#logs")).toBeVisible();
    await expect(page.locator("section#jobs")).not.toBeVisible();
  });

  test("admin_mobile_select_navigation_configuration", async ({
    page,
    isMobile,
  }) => {
    if (!isMobile) test.skip();
    await page.goto("/admin");
    await page.selectOption("select.param-onglets-mobile", "#configuration");
    await expect(page.locator("section#configuration")).toBeVisible();
    await expect(page.locator("section#jobs")).not.toBeVisible();
  });

  test("admin_mobile_select_navigation_banniere", async ({
    page,
    isMobile,
  }) => {
    if (!isMobile) test.skip();
    await page.goto("/admin");
    await page.selectOption("select.param-onglets-mobile", "#communication");
    await expect(page.locator("section#communication")).toBeVisible();
    await expect(page.locator("section#jobs")).not.toBeVisible();
  });

  test("admin_mobile_select_navigation_utilisateurs", async ({
    page,
    isMobile,
  }) => {
    if (!isMobile) test.skip();
    await page.goto("/admin");
    await page.selectOption("select.param-onglets-mobile", "#utilisateurs");
    await expect(page.locator("section#utilisateurs")).toBeVisible();
    await expect(page.locator("section#jobs")).not.toBeVisible();
  });

  test("admin_mobile_retour_jobs_depuis_logs", async ({ page, isMobile }) => {
    if (!isMobile) test.skip();
    await page.goto("/admin");
    await page.selectOption("select.param-onglets-mobile", "#logs");
    await page.selectOption("select.param-onglets-mobile", "#jobs");
    await expect(page.locator("section#jobs")).toBeVisible();
    await expect(page.locator("section#logs")).not.toBeVisible();
  });
});

test.describe("Scénario: admin — gestion des utilisateurs", () => {
  test("admin_creerPuisSupprimerUtilisateur_fluxComplet", async ({
    page,
    isMobile,
  }) => {
    const emailTest = `e2e-test-${Date.now()}@example.com`;
    emailsANettoyer.push(emailTest);

    await page.goto("/admin");
    await naviguerVersUtilisateurs(page, isMobile);

    await page.fill('.form-creer-utilisateur input[type="email"]', emailTest);
    await page.click('.form-creer-utilisateur button[type="submit"]');

    const dialog = page.locator("dialog#dialog-invitation");
    await expect(dialog).toBeVisible({ timeout: 5000 });
    await expect(dialog).toContainText(emailTest);
    await page.click("button#btn-fermer-invitation");
    await expect(dialog).not.toBeVisible({ timeout: 3000 });

    const carteUser = page
      .locator(".user-carte")
      .filter({ hasText: emailTest });
    await expect(carteUser).toBeVisible({ timeout: 3000 });

    // .bouton-danger n'est plus unique sur la carte depuis l'ajout du bouton
    // "Verrouiller" — cibler par texte pour rester non ambigu.
    await carteUser.getByRole("button", { name: "Supprimer" }).click();
    // Nom accessible annoncé par le lecteur d'écran : l'objet de la confirmation.
    await expect(
      page.getByRole("dialog", { name: "Supprimer ce compte ?" }),
    ).toBeVisible({ timeout: 3000 });
    await page.click("button#dialog-supprimer-user-confirmer");
    await confirmerIdentiteAdmin(page);

    await expect(
      page.locator(".user-carte").filter({ hasText: emailTest }),
    ).not.toBeVisible({ timeout: 5000 });
  });
});

test.describe("Scénario: admin — modification utilisateur", () => {
  test("admin_modifierNom_sauvegarde", async ({ page, isMobile }) => {
    const emailTest = `e2e-nom-${Date.now()}@example.com`;
    emailsANettoyer.push(emailTest);

    await page.goto("/admin");
    await naviguerVersUtilisateurs(page, isMobile);

    await page.fill('.form-creer-utilisateur input[type="email"]', emailTest);
    await page.click('.form-creer-utilisateur button[type="submit"]');
    const dialogInvit = page.locator("dialog#dialog-invitation");
    await expect(dialogInvit).toBeVisible({ timeout: 5000 });
    await page.click("button#btn-fermer-invitation");
    await expect(dialogInvit).not.toBeVisible({ timeout: 3000 });

    const carteUser = page
      .locator(".user-carte")
      .filter({ hasText: emailTest });
    await carteUser.locator("button", { hasText: "Modifier" }).click();
    await carteUser
      .locator('input[placeholder="Nom d\'affichage"]')
      .fill("Alice Test");
    await carteUser
      .locator("button.bouton-primaire", { hasText: "Enregistrer" })
      .click();

    await expect(
      page.locator(".user-carte").filter({ hasText: emailTest }),
    ).toContainText("Alice Test", { timeout: 5000 });
  });

  test("admin_changementRole_dialogConfirmation", async ({
    page,
    isMobile,
  }) => {
    const emailTest = `e2e-role-${Date.now()}@example.com`;
    emailsANettoyer.push(emailTest);

    await page.goto("/admin");
    await naviguerVersUtilisateurs(page, isMobile);

    await page.fill('.form-creer-utilisateur input[type="email"]', emailTest);
    await page.click('.form-creer-utilisateur button[type="submit"]');
    const dialogInvit = page.locator("dialog#dialog-invitation");
    await expect(dialogInvit).toBeVisible({ timeout: 5000 });
    await page.click("button#btn-fermer-invitation");
    await expect(dialogInvit).not.toBeVisible({ timeout: 3000 });

    const carteUser = page
      .locator(".user-carte")
      .filter({ hasText: emailTest });
    await carteUser.locator("button", { hasText: "Modifier" }).click();
    await carteUser
      .locator('select[aria-label="Rôle de l\'utilisateur"]')
      .selectOption("admin");
    await carteUser
      .locator("button.bouton-primaire", { hasText: "Enregistrer" })
      .click();

    await expect(page.locator("dialog#dialog-confirmer-role")).toBeVisible({
      timeout: 3000,
    });
    await page.click("button#dialog-confirmer-role-annuler");
    await expect(
      page.locator("dialog#dialog-confirmer-role"),
    ).not.toBeVisible();
  });

  test("admin_revocationAdmin_badgeEtAnnulation", async ({
    page,
    isMobile,
  }) => {
    const emailTest = `e2e-revoc-${Date.now()}@example.com`;
    emailsANettoyer.push(emailTest);

    await page.goto("/admin");
    await naviguerVersUtilisateurs(page, isMobile);

    await page.fill('.form-creer-utilisateur input[type="email"]', emailTest);
    await page.click('.form-creer-utilisateur button[type="submit"]');
    const dialogInvit = page.locator("dialog#dialog-invitation");
    await expect(dialogInvit).toBeVisible({ timeout: 5000 });
    await page.click("button#btn-fermer-invitation");
    await expect(dialogInvit).not.toBeVisible({ timeout: 3000 });

    const carteUser = page
      .locator(".user-carte")
      .filter({ hasText: emailTest });
    await carteUser.locator("button", { hasText: "Modifier" }).click();
    await carteUser
      .locator('select[aria-label="Rôle de l\'utilisateur"]')
      .selectOption("admin");
    await carteUser
      .locator("button.bouton-primaire", { hasText: "Enregistrer" })
      .click();
    await expect(page.locator("dialog#dialog-confirmer-role")).toBeVisible({
      timeout: 3000,
    });
    await page.click("button#dialog-confirmer-role-ok");
    await confirmerIdentiteAdmin(page);
    await expect(
      page
        .locator(".user-carte")
        .filter({ hasText: emailTest })
        .locator(".badge-info"),
    ).toBeVisible({ timeout: 5000 });

    const carteAdmin = page
      .locator(".user-carte")
      .filter({ hasText: emailTest });
    await carteAdmin.locator("button", { hasText: "Modifier" }).click();
    await carteAdmin
      .locator('select[aria-label="Rôle de l\'utilisateur"]')
      .selectOption("user");
    await carteAdmin
      .locator("button.bouton-primaire", { hasText: "Enregistrer" })
      .click();
    await expect(page.locator("dialog#dialog-confirmer-role")).toBeVisible({
      timeout: 3000,
    });
    await page.click("button#dialog-confirmer-role-ok");

    const carteRevoc = page
      .locator(".user-carte")
      .filter({ hasText: emailTest });
    await expect(
      carteRevoc.locator(".badge-avertissement", { hasText: "révocation" }),
    ).toBeVisible({ timeout: 5000 });

    await carteRevoc
      .locator("button", { hasText: "Annuler la révocation" })
      .click();
    await expect(
      carteRevoc.locator(".badge-avertissement", { hasText: "révocation" }),
    ).not.toBeVisible({ timeout: 5000 });
  });

  /**
   * Avant correctif, une rétrogradation admin→user passait par un endpoint dédié
   * (/revoquer-admin) distinct du PATCH — toute modification nom/email saisie dans le même
   * formulaire était silencieusement perdue.
   */
  test("admin_retrogradationCombineeAvecNom_conserveLeNom", async ({
    page,
    isMobile,
  }) => {
    const emailTest = `e2e-retro-nom-${Date.now()}@example.com`;
    emailsANettoyer.push(emailTest);

    await page.goto("/admin");
    await naviguerVersUtilisateurs(page, isMobile);

    await page.fill('.form-creer-utilisateur input[type="email"]', emailTest);
    await page.click('.form-creer-utilisateur button[type="submit"]');
    const dialogInvit = page.locator("dialog#dialog-invitation");
    await expect(dialogInvit).toBeVisible({ timeout: 5000 });
    await page.click("button#btn-fermer-invitation");
    await expect(dialogInvit).not.toBeVisible({ timeout: 3000 });

    const carteUser = page
      .locator(".user-carte")
      .filter({ hasText: emailTest });
    await carteUser.locator("button", { hasText: "Modifier" }).click();
    await carteUser
      .locator('select[aria-label="Rôle de l\'utilisateur"]')
      .selectOption("admin");
    await carteUser
      .locator("button.bouton-primaire", { hasText: "Enregistrer" })
      .click();
    await expect(page.locator("dialog#dialog-confirmer-role")).toBeVisible({
      timeout: 3000,
    });
    await page.click("button#dialog-confirmer-role-ok");
    await confirmerIdentiteAdmin(page);
    // Attendre le badge admin avant de recliquer « Modifier » : sinon la fermeture du formulaire de
    // la sauvegarde encore en vol referme l'édition rouverte.
    await expect(
      page
        .locator(".user-carte")
        .filter({ hasText: emailTest })
        .locator(".badge-info"),
    ).toBeVisible({ timeout: 5000 });

    const carteAdmin = page
      .locator(".user-carte")
      .filter({ hasText: emailTest });
    await carteAdmin.locator("button", { hasText: "Modifier" }).click();
    await carteAdmin
      .locator('input[placeholder="Nom d\'affichage"]')
      .fill("Nom Conserve");
    await carteAdmin
      .locator('select[aria-label="Rôle de l\'utilisateur"]')
      .selectOption("user");
    await carteAdmin
      .locator("button.bouton-primaire", { hasText: "Enregistrer" })
      .click();
    await expect(page.locator("dialog#dialog-confirmer-role")).toBeVisible({
      timeout: 3000,
    });
    await page.click("button#dialog-confirmer-role-ok");

    await expect(
      page.locator(".user-carte").filter({ hasText: emailTest }),
    ).toContainText("Nom Conserve", { timeout: 5000 });
  });
});

test.describe("Scénario: admin — onglet Sources", () => {
  test("admin_desktop_section_sources_visible", async ({ page, isMobile }) => {
    if (isMobile) test.skip();
    await page.goto("/admin");
    await page.locator('a[href="#sources"]').click();
    await expect(page.locator("section#sources")).toBeVisible();
    await expect(page.locator("section#jobs")).not.toBeVisible();
  });

  test("admin_mobile_select_navigation_sources", async ({ page, isMobile }) => {
    if (!isMobile) test.skip();
    await page.goto("/admin");
    await page.selectOption("select.param-onglets-mobile", "#sources");
    await expect(page.locator("section#sources")).toBeVisible();
    await expect(page.locator("section#jobs")).not.toBeVisible();
  });

  test("admin_sources_cartes_visibles", async ({ page, isMobile }) => {
    if (isMobile) test.skip();
    await page.goto("/admin");
    await page.locator('a[href="#sources"]').click();
    await expect(page.locator("section#sources")).toBeVisible();
    // Quatre sources fixes, plus une carte par site de salle qui a des salles.
    for (const nom of ["Ticketmaster", "Eventim", "Deezer", "Wikidata"]) {
      await expect(page.locator(".source-nom", { hasText: nom })).toHaveCount(
        1,
      );
    }
    await expect
      .poll(() => page.locator(".source-carte").count())
      .toBeGreaterThanOrEqual(4);
    await expect(page.locator(".source-carte-large")).toHaveCount(1);
    await expect(page.locator(".source-carte-large")).toContainText(
      "Ticketmaster",
    );
  });

  test("admin_jobs_quota_tm_absent_depuis_jobs", async ({ page, isMobile }) => {
    if (isMobile) test.skip();
    await page.goto("/admin");
    await expect(
      page.locator("section#jobs .quota-tm-carte"),
    ).not.toBeAttached();
  });

  test("admin_sources_nePresentePlusDeListeDeSalles", async ({
    page,
    isMobile,
  }) => {
    await page.goto("/admin");
    if (isMobile) {
      await page.selectOption("select.param-onglets-mobile", "#sources");
    } else {
      await page.locator('a[href="#sources"]').click();
    }
    await expect(page.locator("section#sources")).toBeVisible();
    await expect
      .poll(() => page.locator(".source-carte").count())
      .toBeGreaterThanOrEqual(4);
    await expect(page.locator("table#table-sources-salles")).toHaveCount(0);
    await expect(
      page.getByRole("button", { name: "Avec lieu Eventim" }),
    ).toHaveCount(0);
  });

  test("admin_referentielSalles_filtreSansSource", async ({
    page,
    isMobile,
  }) => {
    if (isMobile) test.skip();
    await page.goto("/admin?entite=salle#referentiel");
    const filtre = page.getByLabel("Sans source");
    await expect(filtre).toBeVisible();
    await filtre.check();
    await expect(
      page.locator("table[aria-label='Référentiel salles'] tbody tr").first(),
    ).toBeVisible();
    await filtre.uncheck();
  });

  // Le lieu Eventim d'une salle se gère depuis le Référentiel : saisie, enregistrement, retrait.
  test("admin_referentielSalles_lieuEventim_dialogue_enregistreEtRetire", async ({
    page,
    isMobile,
  }) => {
    if (isMobile) test.skip();
    const ctx = await creerContexteAdmin();
    try {
      const suffixe = Date.now();
      const nom = `Narval${suffixe}`;
      const salle = await creerSalleReferentiel(ctx, nom);
      const libelle = `LIEU E2E ${suffixe}`;

      await page.goto(
        `/admin?entite=salle&recherche=${encodeURIComponent(nom)}#referentiel`,
      );
      const ligne = page.locator("tbody tr", { hasText: nom });
      await ligne.getByRole("button", { name: "Lieu Eventim" }).click();
      const dialogue = page.getByRole("dialog");
      await expect(dialogue).toContainText(`Lieu Eventim de « ${nom} »`);

      await dialogue.getByLabel("Nom exact du lieu").fill(libelle);
      await dialogue.getByRole("button", { name: "Enregistrer" }).click();
      await expect(page.getByText("Lieu Eventim enregistré.")).toBeVisible();
      await expect(
        dialogue.getByRole("button", { name: "Lancer un fetch" }),
      ).toBeVisible();
      await dialogue.locator("button", { hasText: "Fermer" }).click();
      await expect(ligne).toContainText(`Lieu Eventim : ${libelle}`);

      const retrait = await ctx.put(`/api/admin/salles/${salle}/lieu-eventim`, {
        data: { libelle: "" },
      });
      expect(retrait.status()).toBe(200);
    } finally {
      await ctx.dispose();
    }
  });

  test("admin_sources_couvertureDepartements_visible", async ({
    page,
    isMobile,
  }) => {
    await page.goto("/admin");
    if (isMobile) {
      await page.selectOption("select.param-onglets-mobile", "#sources");
    } else {
      await page.locator('a[href="#sources"]').click();
    }
    const bloc = page.locator("section#sources .param-bloc", {
      hasText: "Couverture par département",
    });
    await expect(bloc).toBeVisible();
    await expect(
      bloc.locator(
        "table[aria-label='Départements sans concert à venir'], p.etat-vide-texte",
      ),
    ).toBeVisible();
  });

  test("admin_couvertureDepartements_api_codeInvalide_retourne400", async () => {
    const ctx = await creerContexteAdmin();
    try {
      const rep = await ctx.post(
        "/api/admin/couverture-departements/abc123/reconnaitre",
      );
      expect(rep.status()).toBe(400);
      const liste = await ctx.get("/api/admin/couverture-departements");
      expect(liste.status()).toBe(200);
      expect(Array.isArray((await liste.json()).departements)).toBe(true);
    } finally {
      await ctx.dispose();
    }
  });

  // Ce test effectue un appel HTTP réel vers l'API Eventim — une défaillance réseau
  // transitoire peut le faire échouer. retries: 1 tolère un incident passager sans masquer un vrai bug.
  test.describe("admin_sources_api_tester_lieuEventim_connu (réseau externe)", () => {
    test.describe.configure({ retries: 1 });

    test("admin_sources_api_tester_lieuEventim_connu", async () => {
      const ctx = await creerContexteAdmin();
      try {
        const uuid = "00000000-0000-0000-0000-000000000001";
        const rep = await ctx.post(
          `/api/admin/salles/${uuid}/tester-lieu-eventim`,
          { data: { libelle: "Zénith Paris - La Villette" } },
        );
        expect(rep.status()).toBe(200);
        const corps = await rep.json();
        expect(corps.accessible).toBe(true);
        expect(corps.nbConcerts).toBeGreaterThan(0);
      } finally {
        await ctx.dispose();
      }
    });
  });

  test("admin_sources_api_tester_lieuEventim_vide_retourne404", async () => {
    const ctx = await creerContexteAdmin();
    try {
      const uuid = "00000000-0000-0000-0000-000000000001";
      const rep = await ctx.post(
        `/api/admin/salles/${uuid}/tester-lieu-eventim`,
        { data: { libelle: "  " } },
      );
      expect(rep.status()).toBe(404);
      expect((await rep.json()).accessible).toBe(false);
    } finally {
      await ctx.dispose();
    }
  });

  test("admin_sources_api_modifier_lieuEventim_uuid_invalide_retourne_400", async () => {
    const ctx = await creerContexteAdmin();
    try {
      const rep = await ctx.put("/api/admin/salles/pas-un-uuid/lieu-eventim", {
        data: { libelle: "Accor Arena" },
      });
      expect(rep.status()).toBe(400);
    } finally {
      await ctx.dispose();
    }
  });

  // Un lieu enregistré à la main apparaît dans le Référentiel salles, et un lieu déjà rattaché
  // à une autre salle est refusé (jamais un vol silencieux).
  test("admin_sources_lieuEventim_api_enregistrerPuisConflit", async () => {
    const ctx = await creerContexteAdmin();
    try {
      const suffixe = Date.now();
      const salleA = await creerSalleReferentiel(
        ctx,
        `Ornithorynque${suffixe}`,
      );
      const salleB = await creerSalleReferentiel(ctx, `Kangourou${suffixe}`);
      const libelle = `LIEU E2E ${suffixe}`;

      const repA = await ctx.put(`/api/admin/salles/${salleA}/lieu-eventim`, {
        data: { libelle },
      });
      expect(repA.status()).toBe(200);
      const repListe = await ctx.get(
        `/api/admin/salles?nom=Ornithorynque${suffixe}`,
      );
      const salles: { id: string; lieuEventim: string | null }[] = (
        await repListe.json()
      ).salles;
      expect(salles.find((s) => s.id === salleA)?.lieuEventim).toBe(libelle);

      const repB = await ctx.put(`/api/admin/salles/${salleB}/lieu-eventim`, {
        data: { libelle },
      });
      expect(repB.status()).toBe(409);

      const repRetrait = await ctx.put(
        `/api/admin/salles/${salleA}/lieu-eventim`,
        { data: { libelle: "" } },
      );
      expect(repRetrait.status()).toBe(200);
    } finally {
      await ctx.dispose();
    }
  });
});

test.describe("Scénario: admin — onglet Jobs (cartes par thème)", () => {
  test("admin_jobs_themes_recuperationEtPurges_visibles", async ({ page }) => {
    await page.goto("/admin");
    await expect(
      page.locator("section#jobs .param-bloc", {
        hasText: "Récupération des concerts",
      }),
    ).toBeVisible();
    await expect(
      page.locator("section#jobs .param-bloc", { hasText: "Purges" }),
    ).toBeVisible();
  });

  // Chaque job s'affiche sous son nom : aucun identifiant technique (ex. gerer:comptes-inactifs).
  test("admin_jobs_aucunIdentifiantTechniqueAffiche", async ({ page }) => {
    await page.goto("/admin");
    await expect(page.locator("section#jobs .job-carte").first()).toBeVisible();
    const libelles = await page
      .locator("section#jobs .job-carte-libelle")
      .allInnerTexts();
    expect(libelles.length).toBeGreaterThan(0);
    for (const libelle of libelles) {
      expect(libelle).not.toMatch(/^[a-z]+:[a-z:-]+$/);
    }
    await expect(
      page.locator("section#jobs .param-bloc", { hasText: "À classer" }),
    ).not.toBeAttached();
  });

  test("admin_jobs_boutonRelancerGlobal_dansRecuperationSeulement", async ({
    page,
  }) => {
    await page.goto("/admin");
    const recuperation = page.locator("section#jobs .param-bloc", {
      hasText: "Récupération des concerts",
    });
    await expect(recuperation.locator("button#btn-relancer")).toBeVisible();
    await expect(page.locator("section#jobs button#btn-relancer")).toHaveCount(
      1,
    );
  });

  test("admin_jobs_boutonRelancerParJob_presentDansPurges", async ({
    page,
  }) => {
    await page.goto("/admin");
    const purges = page.locator("section#jobs .param-bloc", {
      hasText: "Purges",
    });
    await expect(
      purges
        .locator(".job-carte")
        .first()
        .getByRole("button", { name: "Relancer" }),
    ).toBeVisible();
  });
});

test.describe("Scénario: admin — API endpoints", () => {
  test("api_admin_jobs_retourne_200", async ({ request }) => {
    const rep = await request.get("/api/admin/jobs");
    expect(rep.status()).toBe(200);
  });

  test("api_admin_info_retourne_200", async ({ request }) => {
    const rep = await request.get("/api/admin/info");
    expect(rep.status()).toBe(200);
  });

  test("api_admin_non_accessible_sans_session", async ({ browser }) => {
    const ctx = await browser.newContext({ storageState: undefined });
    const rep = await ctx.request.get("/api/admin/jobs");
    expect(rep.status()).toBe(401);
    await ctx.close();
  });

  /**
   * Aucun test ne vérifiait qu'un utilisateur authentifié mais non-admin (rôle
   * insuffisant, distinct de l'absence totale de session) reçoit bien 403 sur /api/admin/**
   * (SecurityConfiguration.java, .requestMatchers("/api/admin/**").hasRole("ADMIN")).
   */
  test("api_admin_non_accessible_avec_role_utilisateur", async () => {
    const ctx = await playwrightRequest.newContext({
      baseURL: BASE_URL,
      storageState: FICHIER_AUTH_USER,
    });
    try {
      const rep = await ctx.get("/api/admin/jobs");
      expect(rep.status()).toBe(403);
    } finally {
      await ctx.dispose();
    }
  });

  test("api_admin_sources_retourne_200", async ({ request }) => {
    const rep = await request.get("/api/admin/sources");
    expect(rep.status()).toBe(200);
    const corps = await rep.json();
    expect(Array.isArray(corps.sources)).toBe(true);
    const ids = corps.sources.map((s: { id: string }) => s.id);
    // Quatre sources fixes, plus un site de salle par préfixe d'identifiant de salle.
    expect(corps.sources.length).toBeGreaterThanOrEqual(4);
    expect(
      ids.filter((id: string) => !id.startsWith("site_salle:")).length,
    ).toBe(4);
    expect(ids).toContain("ticketmaster");
    expect(ids).toContain("eventim");
    expect(ids).toContain("deezer");
    expect(ids).not.toContain("digitick");
    expect(ids).toContain("wikidata");

    // TM, Eventim et Deezer doivent exposer un décompte d'items suivis, comme Wikidata, pour que
    // les cartes admin affichent le nombre de salles et d'artistes suivis.
    type Source = {
      id: string;
      nbSallesConfigurees: number | null;
      nbArtistesConfigures: number | null;
    };
    const sources: Source[] = corps.sources;
    const tm = sources.find((s) => s.id === "ticketmaster")!;
    const eventim = sources.find((s) => s.id === "eventim")!;
    const deezer = sources.find((s) => s.id === "deezer")!;
    expect(tm.nbSallesConfigurees).not.toBeUndefined();
    expect(tm.nbArtistesConfigures).not.toBeUndefined();
    expect(eventim.nbSallesConfigurees).not.toBeUndefined();
    expect(eventim.nbArtistesConfigures).not.toBeUndefined();
    expect(deezer.nbArtistesConfigures).not.toBeUndefined();
  });

  test("api_admin_revoquerAdmin_soiMeme_retourne400", async ({ request }) => {
    const repUsers = await request.get("/api/admin/utilisateurs");
    const { utilisateurs: users } = await repUsers.json();
    const moi = users.find(
      (u: { username: string }) => u.username === "e2eadmin",
    );
    expect(moi).toBeDefined();
    const rep = await request.post(
      `/api/admin/utilisateurs/${moi.id}/revoquer-admin`,
    );
    expect(rep.status()).toBe(400);
  });

  // AnnulerRevocationAdmin était le seul endpoint de gestion utilisateur sans garde
  // userId === adminId — un admin en cours de révocation pouvait annuler sa propre révocation.
  test("api_admin_annulerRevocationAdmin_soiMeme_retourne400", async ({
    request,
  }) => {
    const repProfil = await request.get("/api/user/profile");
    const profil = await repProfil.json();
    const rep = await request.delete(
      `/api/admin/utilisateurs/${profil.id}/revoquer-admin`,
    );
    expect(rep.status()).toBe(400);
  });

  // Bouton "Relancer" par job de maintenance.
  test("api_admin_jobsRelancer_typeJobConnu_retourne200", async ({
    request,
  }) => {
    const rep = await request.post(
      "/api/admin/jobs/relancer?typeJob=" +
        encodeURIComponent("purger:logs-admin"),
    );
    expect(rep.status()).toBe(200);
  });

  /**
   * Le worker retourne 400 (erreur cliente) pour un typeJob inconnu, jamais 503 — avant
   * correctif, WorkerProxyService masquait tous les échecs (400, 5xx, injoignable) sous un 503
   * générique, ce qui égarait le diagnostic d'un admin.
   */
  test("api_admin_jobsRelancer_typeJobInconnu_retourne400", async ({
    request,
  }) => {
    const rep = await request.post(
      "/api/admin/jobs/relancer?typeJob=" +
        encodeURIComponent("job:inexistant"),
    );
    expect(rep.status()).toBe(400);
  });
});

test.describe("Scénario: admin — onglet Communication", () => {
  // La notification de nouvelle version est un envoi aux utilisateurs : onglet Communication,
  // plus Configuration. L'incident de sécurité vient en dernier, à part.
  test("admin_communication_notificationVersionPuisIncidentEnDernier", async ({
    page,
  }) => {
    await page.goto("/admin#communication");
    const section = page.locator("#communication");
    const version = section.getByRole("button", {
      name: "Notifier la nouvelle version",
    });
    await expect(version).toBeVisible();
    const exceptionnelle = section.getByRole("group", {
      name: "Communication exceptionnelle",
    });
    await expect(
      exceptionnelle.getByRole("heading", {
        name: "Communication d'incident de sécurité",
      }),
    ).toBeVisible();
    const positions = await Promise.all(
      [version, exceptionnelle].map(async (l) => (await l.boundingBox())!.y),
    );
    expect(positions[0]).toBeLessThan(positions[1]);

    await page.goto("/admin#configuration");
    await expect(page.locator("section#configuration")).toBeVisible();
    await expect(
      page.getByRole("button", { name: "Notifier la nouvelle version" }),
    ).toHaveCount(0);
  });

  // Le modèle pré-rempli bloque la publication tant qu'un champ entre crochets reste à
  // compléter ; le test ne publie jamais (emails et push réels).
  test("admin_incident_modelePreRempli_publicationBloqueeTantQueIncomplet", async ({
    page,
  }) => {
    await page.goto("/admin#communication");
    await expect(page.locator("#incident-titre")).toHaveValue(
      "Incident de sécurité sur Strapontin",
    );
    await expect(page.locator("#incident-message")).toHaveValue(
      /\[nature de l'incident\]/,
    );
    const publier = page.getByRole("button", {
      name: "Publier la communication",
    });
    await expect(publier).toBeDisabled();

    await page
      .locator("#incident-message")
      .fill(
        "Le 2 octobre, un accès non autorisé a été détecté. Contact : admin.",
      );

    await expect(publier).toBeEnabled();
  });
});

test.describe("Scénario: admin — configuration protégée", () => {
  // Refusé sans mot de passe : la configuration du dev reste inchangée.
  test("admin_urlPublique_sansMotDePasse_dialogueDemandeEtAbandonSansEffet", async ({
    page,
  }) => {
    await page.goto("/admin#configuration");
    const groupe = page
      .locator("section#configuration .config-groupe-item")
      .filter({ hasText: "PUBLIC_BASE_URL" });
    const avant = await groupe.innerText();

    await groupe.locator("[name=valeur]").fill("https://ailleurs.example");
    await groupe.getByRole("button").click();
    const dialogue = page.locator("dialog#dialog-identite-admin");
    await expect(dialogue).toBeVisible();
    await dialogue.getByRole("button", { name: "Annuler" }).click();

    await expect(dialogue).toBeHidden();
    await page.reload();
    await expect(groupe).toHaveText(avant, { useInnerText: true });
  });
});

test.describe("Scénario: admin — renouvellement des clés VAPID", () => {
  // Le test ne confirme jamais : régénérer les clés retire les appareils push réels.
  test("admin_vapid_dialogue_confirmationBloqueeSansMotif", async ({
    page,
  }) => {
    await page.goto("/admin#configuration");
    await expect(page.locator("section#configuration")).toBeVisible();

    await page
      .getByRole("button", { name: /Régénérer les clés VAPID/ })
      .click();
    const dialogue = page.locator("dialog#dialog-vapid");
    await expect(dialogue).toBeVisible();
    const confirmer = dialogue.getByRole("button", { name: "Régénérer" });
    await expect(confirmer).toBeDisabled();

    await dialogue.getByLabel("Motif (obligatoire)").fill("Rotation annuelle");
    await expect(confirmer).toBeEnabled();

    await dialogue.getByRole("button", { name: "Annuler" }).click();
    await expect(dialogue).toBeHidden();
  });
});
