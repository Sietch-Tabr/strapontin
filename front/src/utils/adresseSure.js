// Une adresse d'une autre origine ou illisible, reçue dans une notification, n'est jamais ouverte.
export function adresseSure(adresse, origine) {
  try {
    const url = new URL(adresse || "/", origine);
    // Un chemin commençant par « // » se lirait comme une adresse d'un autre hôte.
    const chemin = (url.pathname + url.search + url.hash).replace(/^\/+/, "/");
    return url.origin === origine ? chemin : "/";
  } catch {
    return "/";
  }
}
