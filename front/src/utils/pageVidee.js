/**
 * Page à relire quand la page demandée s'est vidée, son dernier élément venant d'être traité.
 *
 * @param {number} nombre éléments reçus
 * @param {number} page page reçue, à partir de 0
 * @param {number} totalPages nombre de pages reçu
 * @returns {number|null} la dernière page existante, ou `null` s'il n'y a rien à relire
 */
export function pageVidee(nombre, page, totalPages) {
  if (nombre > 0 || page === 0 || page < totalPages) return null;
  return Math.max(totalPages - 1, 0);
}
