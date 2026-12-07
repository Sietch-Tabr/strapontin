// Titre d'onglet d'une page : « Nom de la page · Strapontin ». L'accueil et les pages de
// connexion, sans titre propre, gardent le nom de l'application.
const NOM_APPLICATION = "Strapontin";

export function titreOnglet(titrePage) {
  return titrePage ? `${titrePage} · ${NOM_APPLICATION}` : NOM_APPLICATION;
}
