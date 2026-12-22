// Hôte SSH du serveur visé : une écriture SQL doit atteindre la base que la suite interroge.
const URL_VISEE = process.env["E2E_BASE_URL"] ?? "http://192.168.20.78:8080";

export const LXC_DEV_HOTE =
  process.env["E2E_SSH_HOTE"] ?? `root@${new URL(URL_VISEE).hostname}`;
