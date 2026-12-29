import { describe, expect, it } from "vitest";
import { decrireControle } from "./controlesResend.js";

describe("decrireControle", () => {
  it("donne la correction d'un contrôle en échec et propose son détail", () => {
    const c = decrireControle({
      id: "api_keys.recently_used",
      statut: "failed",
      constats: 2,
    });
    expect(c.statut).toBe("À corriger");
    expect(c.correction).toContain("Supprimer les clés");
    expect(c.detaillable).toBe(true);
  });

  it("ne propose pas le détail des membres, refusé aux clés d'API", () => {
    expect(
      decrireControle({
        id: "members.mfa_enabled",
        statut: "failed",
        constats: 1,
      }).detaillable,
    ).toBe(false);
  });

  it("ne demande rien pour un contrôle conforme", () => {
    const c = decrireControle({ id: "team.owner_ratio", statut: "passed" });
    expect(c.correction).toBe("");
    expect(c.detaillable).toBe(false);
  });

  it("montre un contrôle ou un statut inconnu sans le dire conforme", () => {
    const c = decrireControle({ id: "nouveau.controle", statut: "unknown" });
    expect(c.libelle).toBe("nouveau.controle");
    expect(c.statut).toBe("Indéterminé");
  });
});
