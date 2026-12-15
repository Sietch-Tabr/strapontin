#!/bin/bash
# Gabarit de l'accès aux conteneurs du projet, utilisé par les skills et l'agent de suivi.
# Copier en .claude/scripts/acces.local.sh (ignoré par git) puis implémenter les deux
# opérations pour son infrastructure. La procédure d'accès réelle n'est jamais versionnée.
#
# Usage :
#   acces.local.sh <cible> exec "<commande>"     exécute une commande dans le conteneur
#   acces.local.sh <cible> psql <fichier.sql>    exécute un fichier SQL sur la base strapontin
#   acces.local.sh hote exec "<commande>"        exécute une commande sur l'hôte des conteneurs
#   acces.local.sh <cible> copier <fichier> <cible-dest> <fichier-dest>
#                                                copie un fichier d'un conteneur à un autre
#
#   acces.local.sh <cible> lire "<commande>"     lecture seule : liste blanche de commandes (journalctl,
#                                                grep, head, tail, sort, uniq, wc, cut, df, ls, systemctl
#                                                list-timers, pct exec <conteneur> -- ...), tubes seuls,
#                                                chemins limités aux journaux et au dossier applicatif
#   acces.local.sh <cible> sql-lecture <f.sql>   SQL de lecture seule (mots-clés d'écriture refusés,
#                                                transaction PostgreSQL en lecture seule)
#   acces.local.sh prod api-eventim <json-b64>   recherche publique Eventim depuis le conteneur
#   acces.local.sh prod tm-attractions <id>...   noms d'attractions Ticketmaster ; la clé est déchiffrée
#                                                dans le conteneur et n'en sort jamais
#
# Les opérations lire, sql-lecture, api-eventim et tm-attractions n'écrivent rien : elles sont
# autorisées d'avance dans .claude/settings.local.json. exec, psql et copier restent gardées.
#
# Cibles : prod, dev (et hote pour l'hôte lui-même).

set -euo pipefail

cible="${1:?cible manquante (prod, dev, hote)}"
operation="${2:?opération manquante (exec, psql, copier, lire, sql-lecture, api-eventim, tm-attractions)}"
shift 2

case "$operation" in
  exec | psql | copier | lire | sql-lecture | api-eventim | tm-attractions)
    echo "acces.local.sh non configuré : implémenter '$operation' pour la cible '$cible'." >&2
    exit 2
    ;;
  *)
    echo "opération inconnue : $operation" >&2
    exit 2
    ;;
esac
