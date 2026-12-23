// Les listes sont gardées dans des shallowRef : seule une nouvelle valeur relance le rendu.

/// Copie des données sans le concert, ni son groupe devenu vide.
export function sansConcert(donnees, groupe, concert) {
  const artistesGroupes = donnees.artistesGroupes.flatMap((g) => {
    if (g !== groupe) return [g];
    const concerts = g.concerts.filter((c) => c !== concert);
    return concerts.length ? [{ ...g, concerts }] : [];
  });
  return { ...donnees, artistesGroupes };
}

/// Copie des données sans le groupe.
export function sansGroupe(donnees, groupe) {
  return {
    ...donnees,
    artistesGroupes: donnees.artistesGroupes.filter((g) => g !== groupe),
  };
}
