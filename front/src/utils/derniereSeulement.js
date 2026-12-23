/// Enveloppe un appel : seul le dernier lancé rend un résultat ou une erreur, les précédents
/// rendent `null`, quel que soit l'ordre des réponses.
export function derniereSeulement(appel) {
  let dernier = 0;
  return async (...args) => {
    const numero = ++dernier;
    try {
      const resultat = await appel(...args);
      return numero === dernier ? { resultat } : null;
    } catch (erreur) {
      if (numero !== dernier) return null;
      throw erreur;
    }
  };
}
