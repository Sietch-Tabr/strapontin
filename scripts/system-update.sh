#!/bin/bash
set -euo pipefail
trap 'echo "ERREUR à la ligne $LINENO : $BASH_COMMAND" >&2' ERR

# system-update.sh — mise à jour système du LXC strapontin
# À exécuter depuis le HOST Proxmox (192.168.1.99) en tant que root
#
# Ordre : sauvegarde vzdump → apt upgrade → vérifier services → healthcheck
# En cas d'échec : retour arrière via la commande affichée
# Pas de « pct snapshot » : un LXC dont un dossier du NAS est monté (mp0, bind) n'a pas cette
# fonction. vzdump en mode snapshot exclut le montage et ne coupe pas le conteneur.

VMID="${1:?Usage: system-update.sh <VMID>}"
# Port de l'actuator du web (le port applicatif sert la SPA et répond 200 à tout chemin inconnu).
PORT_WEB_SANTE="${PORT_WEB_SANTE:-9090}"
STOCKAGE_SAUVEGARDE="${STOCKAGE_SAUVEGARDE:-local}"
DOSSIER_SAUVEGARDE="${DOSSIER_SAUVEGARDE:-/var/lib/vz/dump}"

echo "=== Mise à jour système LXC $VMID ==="

# Le verrou d'exploitation est tenu pendant toute l'opération par une unité du conteneur :
# mise à jour depuis l'administration, restauration et rotation attendent leur tour.
UNITE_VERROU=strapontin-verrou-systeme
CHARGER_VERROU='. /opt/strapontin/exploitation/chemins.sh && . /opt/strapontin/exploitation/verrou.sh'
liberer() {
    pct exec "$VMID" -- systemctl stop "$UNITE_VERROU" > /dev/null 2>&1 || true
}
pct exec "$VMID" -- systemd-run --quiet --collect --unit="$UNITE_VERROU" bash -c \
    "$CHARGER_VERROU"' && prendre_verrou system-update && trap liberer_verrou EXIT \
    && trap "exit 0" TERM && while :; do sleep 5; done'
# Posé après le lancement : un second appel ne doit pas libérer le verrou du premier.
trap liberer EXIT
VERROU_PRIS_PAR_NOUS=0
for _ in 1 2 3 4 5; do
    if pct exec "$VMID" -- bash -c "$CHARGER_VERROU"' && proprietaire_vivant "$VERROU_DIR" \
        && grep -qx system-update "$VERROU_DIR/proprietaire"'; then
        VERROU_PRIS_PAR_NOUS=1
        break
    fi
    sleep 1
done
if [ "$VERROU_PRIS_PAR_NOUS" -ne 1 ]; then
    echo "ERREUR : une opération d'exploitation est en cours sur le LXC $VMID" >&2
    exit 1
fi

# 1. Sauvegarde Proxmox avant toute modification (les deux plus récentes sont conservées)
echo "[1/4] Sauvegarde vzdump..."
vzdump "$VMID" --mode snapshot --storage "$STOCKAGE_SAUVEGARDE" --compress zstd \
    --prune-backups keep-last=2 > /dev/null
ARCHIVE="$(ls -t "$DOSSIER_SAUVEGARDE"/vzdump-lxc-"$VMID"-*.tar.zst | head -1)"
echo "  Archive : $ARCHIVE"
RETOUR_ARRIERE="pct set $VMID --protection 0; pct stop $VMID; pct restore $VMID $ARCHIVE --force"

# 2. apt update + upgrade. La liste noire d'unattended-upgrades ne s'applique pas à apt-get :
# PostgreSQL et Java sont retenus le temps de la mise à jour.
echo "[2/4] apt update + upgrade..."
pct exec "$VMID" -- bash -s <<'MAJ'
export DEBIAN_FRONTEND=noninteractive
apt-get update -qq || exit 1
retenus="$(dpkg-query -W -f='${db:Status-Status} ${Package}\n' 'postgresql-*' 'temurin-*' 2>/dev/null \
    | awk '$1 == "installed" { print $2 }' | grep -vxF "$(apt-mark showhold)")"
[ -z "$retenus" ] || apt-mark hold $retenus > /dev/null || exit 1
trap '[ -z "$retenus" ] || apt-mark unhold $retenus > /dev/null' EXIT
apt-get upgrade -y && apt-get autoremove -y --purge
MAJ

# 3. Vérifier que les services sont toujours actifs
echo "[3/4] Vérification des services..."
SERVICES="postgresql strapontin-web strapontin-worker"
TOUT_OK=1

for SERVICE in $SERVICES; do
    STATUT=$(pct exec "$VMID" -- systemctl is-active "$SERVICE" 2>/dev/null || echo "inactif")
    if [ "$STATUT" != "active" ]; then
        echo "  [AVERTISSEMENT] $SERVICE : $STATUT — tentative de redémarrage..."
        pct exec "$VMID" -- systemctl restart "$SERVICE" || true
        STATUT=$(pct exec "$VMID" -- systemctl is-active "$SERVICE" 2>/dev/null || echo "inactif")
        if [ "$STATUT" != "active" ]; then
            echo "  [ECHEC] $SERVICE toujours inactif après redémarrage"
            TOUT_OK=0
        else
            echo "  [OK] $SERVICE redémarré"
        fi
    else
        echo "  [OK] $SERVICE : actif"
    fi
done

if [ "$TOUT_OK" -eq 0 ]; then
    echo "" >&2
    echo "ERREUR : un ou plusieurs services sont inactifs" >&2
    echo "Pour restaurer l'état précédent :" >&2
    echo "  $RETOUR_ARRIERE" >&2
    exit 1
fi

# 4. Healthcheck applicatif
echo "[4/4] Healthcheck..."
SANTE_OK=0
for _ in $(seq 1 11); do
    if pct exec "$VMID" -- curl -sf "http://localhost:$PORT_WEB_SANTE/actuator/health" 2>/dev/null \
        | grep -q '"status":"UP"'; then
        SANTE_OK=1
        break
    fi
    sleep 3
done

if [ "$SANTE_OK" -ne 1 ]; then
    echo "" >&2
    echo "ERREUR : healthcheck échoué après mise à jour" >&2
    echo "Pour restaurer l'état précédent :" >&2
    echo "  $RETOUR_ARRIERE" >&2
    exit 1
fi

echo ""
echo "=== Mise à jour système réussie ==="
echo ""
echo "Sauvegarde conservée : $ARCHIVE"
echo "Retour arrière, si besoin :"
echo "  $RETOUR_ARRIERE"
