import { readdirSync, readFileSync, statSync } from "node:fs";
import { join, relative } from "node:path";
import { describe, expect, it } from "vitest";

// Contrôle des messages affichés, lu sur les sources : une erreur nomme l'action qui a échoué,
// la confirmation d'un signalement n'a qu'une formule et la double authentification qu'un nom
// côté utilisateur (le terme TOTP reste dans l'administration et les journaux).

const RACINE = new URL(".", import.meta.url).pathname;

function sources(dossier) {
  return readdirSync(dossier).flatMap((nom) => {
    const chemin = join(dossier, nom);
    if (statSync(chemin).isDirectory()) return sources(chemin);
    const utile =
      (nom.endsWith(".vue") || nom.endsWith(".js")) &&
      !nom.endsWith(".test.js") &&
      nom !== "changelogVersions.js";
    return utile ? [chemin] : [];
  });
}

const fichiers = sources(RACINE).map((chemin) => ({
  nom: relative(RACINE, chemin),
  texte: readFileSync(chemin, "utf8"),
}));

const lignesDe = (motif, filtre = () => true) =>
  fichiers
    .filter(filtre)
    .flatMap((f) =>
      f.texte
        .split("\n")
        .map((ligne, i) => ({ nom: f.nom, ligne, numero: i + 1 }))
        .filter((l) => motif.test(l.ligne)),
    )
    .map((l) => `${l.nom}:${l.numero} ${l.ligne.trim()}`);

describe("messages d'erreur", () => {
  it("le contrôle lit bien les sources", () => {
    expect(fichiers.length).toBeGreaterThan(80);
    expect(
      lignesDe(/Impossible d(e|')/).length,
      "aucun message « Impossible de… » trouvé",
    ).toBeGreaterThan(50);
  });

  it("aucun message générique qui ne nomme pas l'action", () => {
    const generiques =
      /"(Erreur\.?|Erreur réseau\.?|Une erreur est survenue\.?)"|Erreur (réseau )?lors /;
    expect(lignesDe(generiques)).toEqual([]);
  });

  it("une erreur réseau demande de vérifier la connexion et de réessayer", () => {
    expect(
      lignesDe(/Vérifiez votre connexion(?! et réessayez)/),
    ).toEqual([]);
  });
});

describe("signalement et double authentification", () => {
  it("une seule formule de confirmation de signalement", () => {
    expect(lignesDe(/Signalement envoyé/)).toEqual([]);
  });

  it("« deux facteurs » ne s'écrit nulle part dans l'application", () => {
    expect(lignesDe(/deux facteurs/i)).toEqual([]);
  });

  it("le sigle TOTP n'apparaît pas dans un texte vu par l'utilisateur", () => {
    const horsAdmin = (f) =>
      !f.nom.startsWith("components/admin/") && f.nom !== "pages/AdminPage.vue";
    const dansUnTexte = /"[^"]*\bTOTP\b[^"]*"|>[^<>]*\bTOTP\b|^\s+[^<>"=]*\bTOTP\b/;
    const ecarts = lignesDe(dansUnTexte, horsAdmin).filter(
      (l) => !/^\S+ (\/\/|\*|\/\*)/.test(l) && !/@param|codeTotp/.test(l),
    );
    expect(ecarts).toEqual([]);
  });
});
