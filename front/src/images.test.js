import { readdirSync, readFileSync, statSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";

const DOSSIER = fileURLToPath(
  new URL(
    "../../java/web/src/main/resources/static/images/",
    import.meta.url,
  ),
);
const OCTETS_MAX = 50 * 1024;
// Préchargées à l'installation : leur poids s'ajoute à chaque nouvelle version.
const OCTETS_MAX_PRECHARGES = 20 * 1024;

const taille = (nom) => statSync(DOSSIER + nom).size;

describe("poids des images", () => {
  it.each(readdirSync(DOSSIER))("%s reste léger", (nom) => {
    expect(taille(nom)).toBeLessThanOrEqual(OCTETS_MAX);
  });

  it("seules des images légères sont préchargées", () => {
    const configuration = readFileSync(
      new URL("../vite.config.js", import.meta.url),
      "utf8",
    );
    const motifs = configuration.match(/"images\/[^"]*"/g);
    expect(motifs).toEqual(['"images/{favicon,icon-192}.png"']);
    const total = taille("favicon.png") + taille("icon-192.png");
    expect(total).toBeLessThanOrEqual(OCTETS_MAX_PRECHARGES);
  });
});
