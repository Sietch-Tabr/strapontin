// Titre d'onglet d'une page : « Nom de la page · Strapontin ». L'accueil, sans titre
// propre, garde le nom de l'application.
const NOM_APPLICATION = "Strapontin";

export function titreOnglet(titrePage) {
  return titrePage ? `${titrePage} · ${NOM_APPLICATION}` : NOM_APPLICATION;
}
