#!/bin/bash
set -euo pipefail

# retention-journaux.sh — rétention de journald (1 Go, 90 jours) : définie une fois, appliquée puis
# contrôlée ; à 100 Mo, il ne remontait qu'à quelques jours.
# Usage (root, sur le LXC) : retention-journaux.sh appliquer | verifier (code 1 si écart)

JOURNALD_CONF="${JOURNALD_CONF:-/etc/systemd/journald.conf.d/strapontin.conf}"

journald_attendu() {
    cat <<'CONF'
[Journal]
Storage=persistent
SystemMaxUse=1G
MaxRetentionSec=90day
CONF
}

verifier() {
    if [ ! -f "$JOURNALD_CONF" ]; then
        echo "[ECART] $JOURNALD_CONF absent : la rétention de journald est celle par défaut"
        return 1
    fi
    if ! journald_attendu | cmp -s - "$JOURNALD_CONF"; then
        echo "[ECART] $JOURNALD_CONF diffère de la configuration attendue (1 Go, 90 jours)"
        return 1
    fi
    echo "[OK]    rétention de journald"
}

appliquer() {
    mkdir -p "$(dirname "$JOURNALD_CONF")"
    if verifier > /dev/null 2>&1; then
        echo "[retention] $JOURNALD_CONF déjà à jour"
        return 0
    fi
    journald_attendu > "$JOURNALD_CONF"
    chmod 0644 "$JOURNALD_CONF"
    if [ -z "${SANS_RECHARGEMENT:-}" ]; then
        systemctl restart systemd-journald
    fi
    echo "[retention] $JOURNALD_CONF écrit"
    verifier
}

case "${1:-}" in
    appliquer) appliquer ;;
    verifier) verifier ;;
    *) echo "Usage : $0 appliquer|verifier" >&2; exit 1 ;;
esac
