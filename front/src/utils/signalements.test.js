import { describe, expect, it } from "vitest";
import {
  actionsSignalement,
  conseilSignalement,
  decisionFiches,
  decrireType,
  formaterDetails,
  formaterLecture,
  formaterSeance,
  libelleEntite,
  situationModifiee,
} from "./signalements.js";

describe("decrireType", () => {
  const catalogue = [
    { type: "doublon_salle", libelle: "Doublon de salle", explication: "x" },
  ];

  it("renvoie le libellé et l'explication du catalogue", () => {
    expect(decrireType(catalogue, "doublon_salle")).toEqual(catalogue[0]);
  });

  it("se replie sur l'identifiant pour un type non décrit", () => {
    expect(decrireType(catalogue, "inconnu")).toEqual({
      libelle: "inconnu",
      explication: "",
      actions: [],
      fermeture: null,
    });
    expect(decrireType(undefined, "inconnu").libelle).toBe("inconnu");
  });
});

describe("libelleEntite", () => {
  it("nomme l'entité avec son genre", () => {
    expect(libelleEntite({ type: "salle", nom: "Zénith" })).toBe(
      "Salle : Zénith",
    );
  });

  it("n'affiche que le genre sans nom", () => {
    expect(libelleEntite({ type: "invariant", nom: null })).toBe("Données");
    expect(libelleEntite({ type: "autre" })).toBe("Élément");
  });
});

describe("formaterDetails", () => {
  it("décompose un objet JSON en couples lisibles", () => {
    expect(
      formaterDetails('{"distanceMetres": 3200, "lieux": ["a", "b"]}'),
    ).toEqual([
      { cle: "distance (m)", valeur: "3200" },
      { cle: "lieux", valeur: "a, b" },
    ]);
  });

  it("rend tel quel un texte non JSON", () => {
    expect(formaterDetails("autre nom|nom")).toEqual([
      { cle: "", valeur: "autre nom|nom" },
    ]);
  });

  it("ignore l'absence de détails", () => {
    expect(formaterDetails(null)).toEqual([]);
  });

  it("fait d'une URL http(s) un lien", () => {
    expect(
      formaterDetails('{"url": "https://www.eventim.fr/event/x-1/"}'),
    ).toEqual([
      {
        cle: "url",
        valeur: "https://www.eventim.fr/event/x-1/",
        lien: "https://www.eventim.fr/event/x-1/",
      },
    ]);
  });

  it("ne fait jamais un lien d'un autre schéma", () => {
    const [couple] = formaterDetails('{"url": "javascript:alert(1)"}');
    expect(couple.lien).toBeUndefined();
  });

  it("renvoie vers Wikidata pour un identifiant d'élément", () => {
    const [couple] = formaterDetails('{"wikidataId": "Q123456"}');
    expect(couple.lien).toBe("https://www.wikidata.org/wiki/Q123456");
  });

  it("ne lie pas un texte qui ressemble seulement à un identifiant", () => {
    const [couple] = formaterDetails('{"nom": "Q123 Arena"}');
    expect(couple.lien).toBeUndefined();
  });
});

describe("actionsSignalement", () => {
  const codes = (signalement, actions) =>
    actionsSignalement(signalement, { actions }).map((a) => a.code);

  it("suit l'ordre donné par le serveur", () => {
    const entite = { type: "evenement", id: "3", nom: "Selah Sue" };
    expect(codes({ entite }, ["fiches", "ecarter"])).toEqual([
      "fiches",
      "ecarter",
    ]);
  });

  it("n'offre la comparaison que si une seconde salle est nommée", () => {
    const entite = { type: "salle", id: "a", nom: "Zénith" };
    expect(codes({ entite }, ["comparer", "voirFiche"])).toEqual(["voirFiche"]);
    expect(
      codes({ entite, autreSalle: { id: "b" } }, ["comparer", "voirFiche"]),
    ).toEqual(["comparer", "voirFiche"]);
  });

  it("n'ouvre pas la fiche d'une entité sans nom", () => {
    const entite = { type: "invariant", id: "a", nom: null };
    expect(codes({ entite }, ["voirFiche", "ecarter"])).toEqual(["ecarter"]);
  });

  it("offre un choix par commune en concurrence", () => {
    const actions = actionsSignalement(
      {
        entite: { type: "salle", id: "a", nom: "Zénith" },
        details: '{"ville": "Lille", "communeCalculee": "Lomme"}',
      },
      { actions: ["commune"] },
    );
    expect(actions.map((a) => a.libelle)).toEqual([
      "Retenir Lille",
      "Retenir Lomme",
    ]);
  });

  it("ne répète pas l'action conseillée", () => {
    const signalement = {
      entite: { type: "salle", id: "a", nom: "Zénith" },
      details: '{"ville": "Lille", "communeCalculee": "Lomme"}',
      recommandation: { action: "commune", valeurs: ["Lomme"], preuve: "x" },
    };
    expect(
      actionsSignalement(signalement, { actions: ["commune"] }).map(
        (a) => a.valeur,
      ),
    ).toEqual(["Lille"]);
  });

  it("n'offre que l'annulation pour un signalement traité", () => {
    expect(codes({ decision: { motif: "x" } }, ["fiches"])).toEqual([
      "annulerDecision",
    ]);
  });
});

describe("conseilSignalement", () => {
  it("traduit une décision sur des fiches", () => {
    expect(
      conseilSignalement({ action: "ANNULER", valeurs: ["a", "b"] }),
    ).toEqual({
      action: "deciderFiches",
      valeur: "ANNULER",
      libelle: "Annoncer annulée : 2 fiches",
    });
  });

  it("nomme la commune à retenir", () => {
    expect(
      conseilSignalement({ action: "commune", valeurs: ["Lomme"] }).libelle,
    ).toBe("Retenir Lomme");
  });

  it("ne propose rien sans recommandation", () => {
    expect(conseilSignalement(null)).toBeNull();
  });
});

describe("decisionFiches", () => {
  it("accorde le message au nombre", () => {
    expect(decisionFiches("ECARTER", 1).fait).toBe("Fiche masquée.");
    expect(decisionFiches("ANNULER", 3).fait).toBe(
      "3 fiches annoncées annulées.",
    );
    expect(decisionFiches("MAINTENIR", 2).fait).toBe("2 fiches maintenues.");
  });
});

describe("fiches comparées", () => {
  it("décrit la séance, heure connue ou non", () => {
    const fiche = { date: "2027-01-04", heure: "20:00:00", salle: "Trianon" };
    expect(formaterSeance(fiche)).toBe("04/01/2027 à 20:00 · Trianon");
    expect(formaterSeance({ ...fiche, heure: null })).toContain(
      "heure inconnue",
    );
  });

  it("dit depuis quand la fiche manque", () => {
    expect(
      formaterLecture({ derniereLecture: "2026-12-20T12:00:00Z", absences: 6 }),
    ).toBe("Lue le 20/12/2026, absente des 6 dernières lectures");
    expect(formaterLecture({ derniereLecture: null, absences: 1 })).toBe(
      "Jamais lue, absente de la dernière lecture",
    );
    expect(formaterLecture({ derniereLecture: null, absences: 0 })).toBe(
      "Jamais lue",
    );
  });
});

describe("situationModifiee", () => {
  const vide = { latitude: "", longitude: "", ville: "", dept: "" };

  it("n'envoie que ce qui change, virgule décimale acceptée", () => {
    const champs = {
      latitude: "48,86",
      longitude: "2.35",
      ville: "Paris",
      dept: "2a",
    };
    expect(situationModifiee({ ville: "Paris" }, champs)).toEqual({
      latitude: 48.86,
      longitude: 2.35,
      dept: "2A",
    });
  });

  it("refuse une position incomplète ou illisible", () => {
    expect(situationModifiee({}, { ...vide, latitude: "48.8" })).toBeNull();
    expect(
      situationModifiee({}, { ...vide, latitude: "x", longitude: "2" }),
    ).toBeNull();
  });

  it("ne demande rien quand rien ne change", () => {
    expect(
      situationModifiee({ ville: "Lille" }, { ...vide, ville: "Lille" }),
    ).toBeNull();
  });
});
