#!/bin/bash
set -euo pipefail

# restore-test.sh — Test à la demande de restauration backup
#
# À exécuter directement SUR Proxmox (root@192.168.1.99), jamais à distance :
# copier le script sur Proxmox puis l'exécuter là-bas. Jamais automatisé en
# cron/CI : donner à un pipeline un accès root à l'hyperviseur serait
# disproportionné, la frontière de sécurité reste infranchissable pour ce confort.
#
# Séquence : vzdump prod (snapshot, non disruptif) → restore → démarrage →
# restauration applicative → health check → destruction
#
# pct clone est délibérément évité : il refuse purement et simplement de
# cloner un conteneur ayant un point de montage bind (mp0, le partage NAS de
# la prod — "unable to clone mountpoint 'mp0' (type bind)"). vzdump gère ce
# cas nativement en excluant le bind mount ("not a volume"), puisque c'est
# le mécanisme déjà utilisé sans incident pour les sauvegardes régulières
# de la prod.
#
# Variable : LXC_PROD_ID (défaut 113), LXC_TEMP_ID (défaut 199)

LXC_PROD_ID="${LXC_PROD_ID:-113}"
LXC_TEMP_ID="${LXC_TEMP_ID:-199}"
WAIT_DEMARRAGE="${WAIT_DEMARRAGE:-60}"
WAIT_RESTORE="${WAIT_RESTORE:-30}"
VZDUMP_ARCHIVE=""

# Ce script détruit LXC_TEMP_ID : jamais la prod, ni un conteneur qu'il n'a pas créé.
if [ "$LXC_TEMP_ID" = "$LXC_PROD_ID" ]; then
    echo "[restore-test] ERREUR : LXC_TEMP_ID désigne la prod (${LXC_PROD_ID})" >&2
    exit 1
fi
if pct status "${LXC_TEMP_ID}" >/dev/null 2>&1 \
    && ! pct config "${LXC_TEMP_ID}" | grep -qx 'hostname: strapontin-restore-test'; then
    echo "[restore-test] ERREUR : le conteneur ${LXC_TEMP_ID} existe et n'est pas un essai de restauration" >&2
    exit 1
fi

cleanup() {
    echo "[restore-test] Nettoyage LXC temporaire ${LXC_TEMP_ID}..."
    pct set "${LXC_TEMP_ID}" --protection 0 2>/dev/null || true
    pct destroy "${LXC_TEMP_ID}" --force 2>/dev/null || true
    [ -n "$VZDUMP_ARCHIVE" ] && rm -f "$VZDUMP_ARCHIVE" "${VZDUMP_ARCHIVE%.tar.zst}.log"
}
trap cleanup EXIT

echo "[restore-test] Suppression de l'éventuel LXC temporaire ${LXC_TEMP_ID} existant..."
pct set "${LXC_TEMP_ID}" --protection 0 2>/dev/null || true
pct destroy "${LXC_TEMP_ID}" --force 2>/dev/null || true

echo "[restore-test] Sauvegarde snapshot de la prod ${LXC_PROD_ID} (non disruptif)..."
vzdump "${LXC_PROD_ID}" --mode snapshot --storage local --compress zstd
VZDUMP_ARCHIVE=$(ls -t /var/lib/vz/dump/vzdump-lxc-${LXC_PROD_ID}-*.tar.zst | head -1)
echo "[restore-test] Archive vzdump : ${VZDUMP_ARCHIVE}"

echo "[restore-test] Restauration en LXC temporaire ${LXC_TEMP_ID}..."
pct restore "${LXC_TEMP_ID}" "${VZDUMP_ARCHIVE}" --storage local-lvm --hostname strapontin-restore-test --force

echo "[restore-test] Désactivation de la protection héritée de la prod..."
pct set "${LXC_TEMP_ID}" --protection 0

# La copie démarre avec les vraies clés et la configuration de la prod (clé d'envoi d'e-mails,
# Ticketmaster, push) : interface débranchée, elle ne peut ni écrire à l'extérieur ni notifier.
# Les contrôles de santé passent par localhost, sans réseau.
echo "[restore-test] Réseau : MAC neuve, interface débranchée (aucun trafic sortant, aucun conflit avec la prod)..."
pct set "${LXC_TEMP_ID}" --net0 name=eth0,bridge=vmbr0,tag=20,ip=manual,link_down=1
pct config "${LXC_TEMP_ID}" | grep -q '^net0:.*link_down=1' \
    || { echo "[restore-test] ERREUR : interface non débranchée, démarrage refusé" >&2; exit 1; }

# La copie reprend les montages de la prod, partage des sauvegardes compris : le réseau coupé
# n'isole pas un montage fait par l'hôte.
for montage in $(pct config "${LXC_TEMP_ID}" | grep -o '^mp[0-9]*' || true); do
    pct set "${LXC_TEMP_ID}" --delete "$montage"
done
if pct config "${LXC_TEMP_ID}" | grep -q '^mp[0-9]'; then
    echo "[restore-test] ERREUR : point de montage non retiré, démarrage refusé" >&2
    exit 1
fi

echo "[restore-test] Démarrage LXC ${LXC_TEMP_ID}..."
pct start "${LXC_TEMP_ID}"

echo "[restore-test] Attente du démarrage des services (${WAIT_DEMARRAGE}s)..."
sleep "${WAIT_DEMARRAGE}"

echo "[restore-test] Recherche du dernier backup local..."
ARCHIVE=$(pct exec "${LXC_TEMP_ID}" -- bash -c 'ls -t /var/opt/strapontin/sauvegardes/strapontin*_*.sql.gz 2>/dev/null | head -1' || true)
if [ -z "$ARCHIVE" ]; then
    echo "[restore-test] ERREUR : aucun backup trouvé dans le LXC ${LXC_TEMP_ID}" >&2
    exit 1
fi
echo "[restore-test] Archive : ${ARCHIVE}"

echo "[restore-test] Exécution de restore.sh sur le LXC ${LXC_TEMP_ID}..."
pct exec "${LXC_TEMP_ID}" -- bash /opt/strapontin/exploitation/restore.sh "${ARCHIVE}"

echo "[restore-test] Attente post-restore (${WAIT_RESTORE}s)..."
sleep "${WAIT_RESTORE}"

echo "[restore-test] Health check web..."
HEALTH=$(pct exec "${LXC_TEMP_ID}" -- curl -sf http://localhost:${PORT_WEB_SANTE:-9090}/actuator/health || echo "ECHEC")
echo "[restore-test] Réponse : ${HEALTH}"
if ! echo "$HEALTH" | grep -q '"status":"UP"'; then
    echo "[restore-test] ERREUR : health check web échoué — restauration invalide" >&2
    exit 1
fi

echo "[restore-test] Health check worker..."
HEALTH_WORKER=$(pct exec "${LXC_TEMP_ID}" -- curl -sf http://localhost:${PORT_WORKER_SANTE:-9091}/actuator/health || echo "ECHEC")
echo "[restore-test] Réponse worker : ${HEALTH_WORKER}"
if ! echo "$HEALTH_WORKER" | grep -q '"status":"UP"'; then
    echo "[restore-test] ERREUR : health check worker échoué" >&2
    exit 1
fi

echo "[restore-test] Test de restauration OK — backup validé"
