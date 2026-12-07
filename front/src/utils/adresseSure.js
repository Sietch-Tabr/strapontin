// Une adresse d'une autre origine ou illisible, reçue dans une notification, n'est jamais ouverte.
export function adresseSure(adresse, origine) {
  try {
    const url = new URL(adresse || "/", origine);
    return url.origin === origine ? url.pathname + url.search + url.hash : "/";
  } catch {
    return "/";
  }
}
