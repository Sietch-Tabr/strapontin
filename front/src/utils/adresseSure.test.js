import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";
import { adresseSure } from "./adresseSure.js";

const ORIGINE = "https://strapontin.test";

describe("adresseSure", () => {
  it("garde un chemin de la même origine avec sa requête et son ancre", () => {
    expect(adresseSure("/spectacles?page=2#haut", ORIGINE)).toBe(
      "/spectacles?page=2#haut",
    );
  });

  it("ramène une adresse absolue de la même origine à son chemin", () => {
    expect(adresseSure(`${ORIGINE}/accueil`, ORIGINE)).toBe("/accueil");
  });

  it("refuse une autre origine", () => {
    expect(adresseSure("https://evil.example/x", ORIGINE)).toBe("/");
  });

  it("refuse une adresse sans protocole vers un autre hôte", () => {
    expect(adresseSure("//evil.example/x", ORIGINE)).toBe("/");
  });

  it("ne rend jamais un chemin qui se lirait comme un autre hôte", () => {
    for (const adresse of [
      "/.//evil.example",
      "/a/..//evil.example",
      `${ORIGINE}//evil.example`,
    ]) {
      const resultat = adresseSure(adresse, ORIGINE);
      expect(resultat, adresse).toBe("/evil.example");
      expect(new URL(resultat, ORIGINE).origin, adresse).toBe(ORIGINE);
    }
  });

  it("refuse le protocole javascript", () => {
    expect(adresseSure("javascript:alert(1)", ORIGINE)).toBe("/");
  });

  it("ramène une adresse absente ou illisible à l'accueil", () => {
    expect(adresseSure(undefined, ORIGINE)).toBe("/");
    expect(adresseSure("http://[", ORIGINE)).toBe("/");
  });

  it("le service worker passe l'origine du site à adresseSure", () => {
    const source = readFileSync(new URL("../sw.js", import.meta.url), "utf8");
    expect(source).toMatch(/adresseSure\([^)]*self\.location\.origin/s);
  });
});
