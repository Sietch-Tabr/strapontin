/**
 * @param {ArrayBuffer|null} connue clé de l'abonnement existant
 * @param {Uint8Array} attendue clé publique du serveur
 * @returns {boolean} vrai si les deux clés sont identiques
 */
export function memeCle(connue, attendue) {
  if (!connue) return false;
  const octets = new Uint8Array(connue);
  return (
    octets.length === attendue.length &&
    octets.every((octet, i) => octet === attendue[i])
  );
}
