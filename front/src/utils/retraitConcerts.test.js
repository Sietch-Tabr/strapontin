import { describe, it, expect } from "vitest";
import { sansConcert, sansGroupe } from "./retraitConcerts.js";

const concerts = [{ id: 1 }, { id: 2 }];
const groupe = { artiste: "A", concerts };
const donnees = { artistesGroupes: [groupe] };

describe("retraitConcerts", () => {
  it("sansConcert_concertRetire_rendDeNouveauxObjets", () => {
    const apres = sansConcert(donnees, groupe, concerts[0]);

    expect(apres).not.toBe(donnees);
    expect(apres.artistesGroupes[0].concerts).toEqual([{ id: 2 }]);
    expect(groupe.concerts).toHaveLength(2);
  });

  it("sansConcert_dernierConcert_retireLeGroupe", () => {
    const seul = { artiste: "B", concerts: [concerts[0]] };

    const apres = sansConcert({ artistesGroupes: [seul] }, seul, concerts[0]);

    expect(apres.artistesGroupes).toEqual([]);
  });

  it("sansGroupe_rendUneNouvelleListe", () => {
    expect(sansGroupe(donnees, groupe).artistesGroupes).toEqual([]);
    expect(donnees.artistesGroupes).toHaveLength(1);
  });
});
