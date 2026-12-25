/**
 * Position de scroll à appliquer après une navigation Vue Router.
 *
 * Remet le scroll en haut de page sur une navigation classique (clic sur un lien) ; restaure
 * la position mémorisée par le navigateur sur un retour/avant (bouton précédent/suivant).
 *
 * @param {import('vue-router').RouteLocationNormalized} to route de destination
 * @param {import('vue-router').RouteLocationNormalized} from route de départ
 * @param {{ left: number, top: number } | null} savedPosition position mémorisée par le
 *   navigateur (non nulle uniquement sur une navigation précédent/suivant)
 * @returns {{ left: number, top: number }|false} position à appliquer, `false` pour ne pas bouger
 */
export function scrollBehavior(to, from, savedPosition) {
  if (from?.query?.ancre && retireSeulementAncre(from, to)) return false;
  return savedPosition ?? { top: 0, left: 0 };
}

/**
 * @param {{ path?: string, query: object }} avant route quittée
 * @param {{ path?: string, query: object }} apres route atteinte
 * @returns {boolean} vrai si la seule différence est le retrait du paramètre `ancre`
 */
export function retireSeulementAncre(avant, apres) {
  if (avant.path !== apres.path || !avant.query.ancre || apres.query.ancre) {
    return false;
  }
  const reste = { ...avant.query };
  delete reste.ancre;
  const cles = Object.keys(reste);
  return (
    cles.length === Object.keys(apres.query).length &&
    cles.every((cle) => String(reste[cle]) === String(apres.query[cle]))
  );
}
