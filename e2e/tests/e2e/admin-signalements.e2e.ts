import { test, expect, type Page } from "@playwright/test";
import { FICHIER_AUTH_ADMIN } from "./global-setup.js";

test.use({ storageState: FICHIER_AUTH_ADMIN });

const SALLE = { type: "salle", id: "s1", nom: "Le Lieu" };

const CATALOGUE = [
  {
    type: "creneau_double_meme_source",
    libelle: "Deux fiches au même créneau",
    explication: "Masquer celle en trop.",
    actions: ["fiches", "plusieursScenes", "ecarter"],
    fermeture: null,
  },
  {
    type: "salle_sans_position",
    libelle: "Salle sans position",
    explication: "Choisir une adresse.",
    actions: ["localiser", "ecarter"],
    fermeture: null,
  },
  {
    type: "fiches_figees",
    libelle: "Fiches à venir sans mise à jour",
    explication: "Deux semaines sans lecture.",
    actions: [],
    fermeture: "se referme dès qu'une collecte relit ces fiches",
  },
];

const entree = (champs: object) => ({
  categorie: "nouveau",
  confiance: "haute",
  detecteLe: "2026-12-28T02:00:00Z",
  details: null,
  autreSalle: null,
  recommandation: null,
  decision: null,
  ...champs,
});

const A_TRAITER = [
  entree({
    id: "1",
    type: "creneau_double_meme_source",
    entite: { type: "evenement", id: "e1", nom: "Nada Surf" },
    recommandation: {
      action: "ECARTER",
      valeurs: ["e2"],
      preuve: "Sa billetterie ne renvoie plus l'une des deux fiches.",
    },
  }),
  entree({ id: "2", type: "salle_sans_position", entite: SALLE }),
];

const PAR_VUE: Record<string, object[]> = {
  A_TRAITER,
  AUTOMATIQUES: [
    entree({
      id: "3",
      type: "fiches_figees",
      entite: { type: "invariant", id: "i", nom: null },
    }),
  ],
  TRAITES: [
    entree({
      id: "4",
      type: "salle_sans_position",
      entite: SALLE,
      decision: {
        resolution: "ecartee",
        motif: "Lieu éphémère",
        priseLe: "2026-12-28T10:00:00Z",
      },
    }),
  ],
};

async function ouvrirOnglet(page: Page) {
  const lien = page.locator('a[href="#a-traiter"]');
  if (await lien.isVisible()) await lien.click();
  else await page.selectOption("select.param-onglets-mobile", "#a-traiter");
}

// Les anomalies réelles du dev changent chaque nuit : l'API est simulée, les envois sont relevés.
async function simuler(page: Page) {
  // Sous WebKit, une interception posée avant le chargement mélange parfois les réponses.
  await page.goto("/admin");
  await expect(page.locator("section#jobs")).toBeVisible();
  const envois: { chemin: string; corps: unknown }[] = [];
  await page.route("**/api/admin/signalements**", async (route) => {
    const url = new URL(route.request().url());
    if (route.request().method() === "POST") {
      envois.push({
        chemin: url.pathname.replace("/api/admin/signalements/", ""),
        corps: route.request().postDataJSON(),
      });
      return route.fulfill({ json: { succes: true } });
    }
    const liste = PAR_VUE[url.searchParams.get("vue") ?? "A_TRAITER"];
    return route.fulfill({
      json: {
        signalements: liste,
        page: 0,
        totalPages: 1,
        total: liste.length,
        totaux: { aTraiter: 2, automatiques: 1, traites: 1 },
        catalogue: CATALOGUE,
      },
    });
  });
  await page.route("**/api/admin/signalements/1/fiches", (route) =>
    route.request().method() === "POST"
      ? route.fallback()
      : route.fulfill({
          json: ["e1", "e2"].map((id, i) => ({
            id,
            artiste: `Fiche ${id}`,
            date: "2027-01-04",
            heure: "20:00:00",
            salle: "Le Lieu",
            ville: "Paris",
            derniereLecture: "2026-12-28T01:00:00Z",
            absences: i * 6,
            nonRenvoyee: i === 1,
            liens: [{ source: "eventim", url: "https://exemple.test/" + id }],
          })),
        }),
  );
  await page.route("**/api/admin/signalements/2/localisation", (route) =>
    route.request().method() === "POST"
      ? route.fallback()
      : route.fulfill({
          json: {
            actuelle: { nom: "Le Lieu", dept: "75" },
            propositions: [
              {
                nom: "Le Lieu",
                latitude: 48.86,
                longitude: 2.35,
                ville: "Paris",
                dept: "75",
              },
            ],
          },
        }),
  );
  await ouvrirOnglet(page);
  const section = page.locator("section#signalements");
  await expect(section.getByText("Nada Surf")).toBeVisible();
  return { section, envois };
}

test.describe("Scénario: admin — traiter une anomalie", () => {
  test("anomalies_recommandation_sAppliqueEnUnClic", async ({ page }) => {
    const { section, envois } = await simuler(page);
    await expect(section.getByText("ne renvoie plus")).toBeVisible();
    await section.getByRole("button", { name: /^Masquer : 1 fiche/ }).click();
    await expect
      .poll(() => envois)
      .toEqual([
        {
          chemin: "1/fiches",
          corps: { decision: "ECARTER", fiches: ["e2"] },
        },
      ]);
  });

  test("anomalies_comparaison_preselectionneLaFicheRecommandee", async ({
    page,
  }) => {
    const { section, envois } = await simuler(page);
    await section.getByRole("button", { name: /^Comparer les fiches/ }).click();
    const dialogue = page.getByRole("dialog", { name: "Fiches concernées" });
    await expect(dialogue.getByText("Plus renvoyée")).toBeVisible();
    await expect(dialogue.getByLabel("Fiche e2")).toBeChecked();
    await expect(dialogue.getByLabel("Fiche e1")).not.toBeChecked();
    await dialogue.getByRole("button", { name: "Annoncer annulée" }).click();
    await page.getByRole("button", { name: "Confirmer" }).click();
    await expect(dialogue).not.toBeVisible();
    expect(envois[0].corps).toEqual({ decision: "ANNULER", fiches: ["e2"] });
  });

  test("anomalies_salleSansPosition_seSitueDepuisUneAdresse", async ({
    page,
  }) => {
    const { section, envois } = await simuler(page);
    await section.getByRole("button", { name: /^Situer la salle/ }).click();
    const dialogue = page.getByRole("dialog", { name: /Situer/ });
    const enregistrer = dialogue.getByRole("button", { name: "Enregistrer" });
    await expect(enregistrer).toBeDisabled();
    await dialogue.getByRole("button", { name: "Le Lieu, Paris, 75" }).click();
    await enregistrer.click();
    await expect(dialogue).not.toBeVisible();
    expect(envois[0]).toEqual({
      chemin: "2/localisation",
      corps: { latitude: 48.86, longitude: 2.35, ville: "Paris" },
    });
  });

  test("anomalies_ecarter_exigeUnMotif", async ({ page }) => {
    const { section, envois } = await simuler(page);
    await section
      .getByRole("button", { name: /^Écarter l'anomalie : Salle/ })
      .click();
    const dialogue = page.getByRole("dialog", { name: /Écarter/ });
    const ecarter = dialogue.getByRole("button", { name: "Écarter" });
    await expect(ecarter).toBeDisabled();
    await dialogue.getByLabel("Motif").fill("Lieu éphémère");
    await ecarter.click();
    await expect(dialogue).not.toBeVisible();
    expect(envois[0]).toEqual({
      chemin: "2/ecarter",
      corps: { motif: "Lieu éphémère" },
    });
  });

  test("anomalies_vues_separentLAutomatiqueEtLeTraite", async ({ page }) => {
    const { section, envois } = await simuler(page);
    await section
      .getByRole("button", { name: "Se referment seules (1)" })
      .click();
    await expect(section.getByText("Rien à faire")).toBeVisible();
    await expect(section.locator(".source-actions button")).toHaveCount(0);

    await section.getByRole("button", { name: "Traitées (1)" }).click();
    await expect(section.getByText("Lieu éphémère")).toBeVisible();
    await section.getByRole("button", { name: /^Annuler la décision/ }).click();
    await expect.poll(() => envois[0]?.chemin).toBe("4/annuler-decision");
  });
});
