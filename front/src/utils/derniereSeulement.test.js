import { describe, it, expect } from "vitest";
import { derniereSeulement } from "./derniereSeulement.js";

describe("derniereSeulement", () => {
  it("derniereSeulement_reponsesDansLeDesordre_ecarteLaPremiere", async () => {
    const resoudre = [];
    const appel = derniereSeulement(() => new Promise((r) => resoudre.push(r)));
    const premiere = appel();
    const seconde = appel();

    resoudre[1]("b");
    resoudre[0]("a");

    expect(await premiere).toBeNull();
    expect(await seconde).toEqual({ resultat: "b" });
  });

  it("derniereSeulement_echecPerime_nEstPasRemonte", async () => {
    const rejeter = [];
    const appel = derniereSeulement(
      () => new Promise((_, r) => rejeter.push(r)),
    );
    const premiere = appel();
    const seconde = appel();

    rejeter[0](new Error("a"));
    rejeter[1](new Error("b"));

    expect(await premiere).toBeNull();
    await expect(seconde).rejects.toThrow("b");
  });
});
