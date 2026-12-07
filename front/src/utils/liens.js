// Liens et cookies sûrs : une adresse reçue d'une source externe ne devient un lien que si son
// schéma est http ou https (jamais javascript: ni data:).

/**
 * @param {string|null|undefined} url adresse à vérifier
 * @returns {string} l'adresse si elle est en http ou https, sinon une chaîne vide
 */
export function urlHttp(url) {
  if (!url || typeof url !== "string") return "";
  try {
    const { protocol } = new URL(url);
    return protocol === "http:" || protocol === "https:" ? url : "";
  } catch {
    return "";
  }
}

/**
 * Attribut `Secure` d'un cookie : posé en HTTPS seulement, un navigateur refusant d'enregistrer
 * un cookie `Secure` reçu en HTTP (poste de développement sur IP privée).
 * @param {string} protocole protocole de la page, `location.protocol` par défaut
 * @returns {string} "; Secure" ou une chaîne vide
 */
export function attributSecure(protocole = globalThis.location?.protocol) {
  return protocole === "https:" ? "; Secure" : "";
}
