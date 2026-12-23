import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";
import { titreOnglet } from "./titrePage.js";

const lire = (chemin) => readFileSync(new URL(chemin, import.meta.url), "utf8");

describe("titreOnglet", () => {
  it("compose « Page · Strapontin »", () => {
    expect(titreOnglet("Mes spectacles")).toBe("Mes spectacles · Strapontin");
  });

  it("garde le nom de l'application sans titre de page", () => {
    expect(titreOnglet(undefined)).toBe("Strapontin");
    expect(titreOnglet("")).toBe("Strapontin");
  });
});

describe("titres des pages, lus sur les sources", () => {
  const routeur = lire("../router/index.js");
  const routes = [
    ...routeur.matchAll(/\{\s*path: "([^"]+)"[\s\S]*?\},?\n\s*(?=\{|\])/g),
  ].map((m) => ({ chemin: m[1], bloc: m[0] }));

  it("le contrôle trouve bien les routes", () => {
    expect(routes.length).toBeGreaterThanOrEqual(14);
  });

  it("chaque page hors accueil, connexion comprise, a son titre d'onglet", () => {
    const sansTitre = routes
      .filter((r) => r.chemin !== "/")
      .filter((r) => !/titre: "[^"]+"/.test(r.bloc))
      .map((r) => r.chemin);
    expect(sansTitre).toEqual([]);
  });

  it("le titre d'onglet reprend le libellé du menu", () => {
    const app = lire("../App.vue");
    const menu = [...app.matchAll(/href: "([^"]+)",\s*label: "([^"]+)"/g)];
    expect(menu.length).toBeGreaterThanOrEqual(7);
    const ecarts = menu
      .map(([, chemin, libelle]) => ({
        chemin,
        libelle,
        route: routes.find((r) => r.chemin === chemin),
      }))
      .filter((e) => e.route && e.chemin !== "/")
      .filter((e) => !e.route.bloc.includes(`titre: "${e.libelle}"`))
      .map((e) => `${e.chemin} : ${e.libelle}`);
    expect(ecarts).toEqual([]);
  });

  it("l'entrée de menu de l'accueil et le titre de la page disent « Accueil »", () => {
    expect(lire("../App.vue")).toContain('label: "Accueil"');
    expect(lire("../pages/AccueilPage.vue")).toContain("<h1>Accueil</h1>");
  });

  it("le menu mobile abrège « Mes spectacles » et garde le nom complet pour les lecteurs d'écran", () => {
    expect(lire("../App.vue")).toContain('libelleCourt: "Spectacles"');
    const barre = lire("../components/layout/BottomNav.vue");
    expect(barre).toContain("item.libelleCourt ?? item.label");
    expect(barre).toContain(
      ':aria-label="item.libelleCourt ? item.label : undefined"',
    );
  });

  it("aucun libellé de menu ou d'onglet n'emploie « Admin », « Logs » ou « Inviter »", () => {
    for (const fichier of [
      "../components/layout/DrawerNav.vue",
      "../components/layout/SidebarNav.vue",
    ]) {
      expect(lire(fichier)).not.toMatch(/^\s+Admin\s*$/m);
    }
    expect(lire("../pages/AdminPage.vue")).toContain('label: "Journaux"');
    expect(lire("../pages/ParametresPage.vue")).toContain(
      'label: "Invitations"',
    );
  });
});
