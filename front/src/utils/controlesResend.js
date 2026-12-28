/// Contrôles de sécurité du compte Resend : nom et correction attendue, en français.

const CONTROLES = {
  "team.mfa_required": [
    "Double authentification imposée à l'équipe",
    "L'imposer dans les réglages d'équipe de Resend.",
  ],
  "team.owner_ratio": [
    "Nombre d'administrateurs",
    "Passer certains administrateurs en simple membre.",
  ],
  "members.mfa_enabled": [
    "Double authentification des membres",
    "Chaque membre l'active dans son profil Resend.",
  ],
  "members.recently_signed_in": [
    "Membres inactifs",
    "Retirer les membres qui n'ont plus besoin de l'accès.",
  ],
  "api_keys.least_privilege": [
    "Clés trop permissives",
    "Limiter à l'envoi une clé qui n'envoie que des emails. Celle de l'application garde l'accès complet, dont dépendent les webhooks et ces contrôles.",
  ],
  "api_keys.recently_used": [
    "Clés inutilisées",
    "Supprimer les clés qui ne servent plus.",
  ],
  "oauth_grants.recently_used": [
    "Applications autorisées inutilisées",
    "Révoquer leur accès.",
  ],
  "sdks.up_to_date": [
    "Version de la bibliothèque Resend",
    "Mettre l'application à jour.",
  ],
};

const STATUTS = {
  passed: { libelle: "Conforme", classe: "badge-succes" },
  failed: { libelle: "À corriger", classe: "badge-avertissement" },
};

/// @param controle `{id, statut, constats}` renvoyé par l'API
/// @return `{libelle, correction, statut, classe, detaillable}` ; un contrôle inconnu garde son
///         identifiant, et la correction n'est donnée que s'il échoue
export function decrireControle(controle) {
  const [libelle, correction] = CONTROLES[controle.id] ?? [controle.id, ""];
  const statut = STATUTS[controle.statut] ?? {
    libelle: "Indéterminé",
    classe: "badge-info",
  };
  const echec = controle.statut === "failed";
  return {
    libelle,
    correction: echec ? correction : "",
    statut: statut.libelle,
    classe: statut.classe,
    // Une clé d'API n'a pas accès aux noms des membres.
    detaillable:
      echec && controle.constats > 0 && !controle.id.startsWith("members."),
  };
}
