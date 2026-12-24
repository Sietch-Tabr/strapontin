// Présélection des lieux d'une salle à déplacer avec les libellés choisis : même
// rapprochement que le serveur (nom normalisé du lieu égal à un libellé normalisé).

const SUBSTITUTS = { ø: "o", ł: "l", đ: "d", ŋ: "n", œ: "oe", æ: "ae", ı: "i" };

/** @param {string} texte @returns {string} texte sans accents ni ponctuation, en minuscules */
export function normaliserNom(texte) {
  return (texte ?? "")
    .toLowerCase()
    .replace(/[øłđŋœæı]/g, (lettre) => SUBSTITUTS[lettre])
    .normalize("NFD")
    .replace(/\p{M}|\$/gu, "")
    .replace(/[ ‘’`\-–—]&[ ‘’`\-–—]/g, " and ")
    .replace(/[^a-z0-9]+/g, " ")
    .trim();
}

/**
 * @param {{identifiant: string, nom: string|null}[]} lieux lieux rattachés à la salle
 * @param {string[]} libelles libellés choisis
 * @returns {string[]} identifiants des lieux dont le nom correspond à un libellé
 */
export function lieuxCorrespondants(lieux, libelles) {
  const noms = new Set(libelles.map(normaliserNom));
  return lieux
    .filter((l) => l.nom && noms.has(normaliserNom(l.nom)))
    .map((l) => l.identifiant);
}
