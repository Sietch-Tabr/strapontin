#!/bin/bash
set -euo pipefail
trap 'echo "ERREUR à la ligne $LINENO : $BASH_COMMAND" >&2' ERR

# provision.sh — provisionnement LXC (stack Java/Spring Boot)
# Usage :
#   bash /tmp/scripts/provision.sh dev   → LXC dev (SPRING_PROFILES_ACTIVE=dev, IP 192.168.20.78)
#   bash /tmp/scripts/provision.sh prod  → LXC prod (IP 192.168.20.79)
#
# Réseau en double pile : le conteneur prend son adresse IPv6 par annonce du routeur. Renseigner au
# besoin RESEAU_IPV6 (préfixe global du site) et PROXY_INVERSE_IPV6 (huit groupes, sans « :: »).
#
# À exécuter depuis le HOST Proxmox en tant que root :
#   scp -r scripts root@192.168.1.99:/tmp/
#   ssh root@192.168.1.99 "bash /tmp/scripts/provision.sh dev|prod"
#
# Pour redéployer proprement : détruire l'ancien LXC d'abord :
#   pct set <VMID> --protection 0
#   pct stop <VMID> && pct destroy <VMID> --destroy-unreferenced-disks 1 --purge 1
#   puis relancer ce script.

# ---------------------------------------------------------------
# Paramètres
# ---------------------------------------------------------------

PROFIL="${1:-}"
if [ "$PROFIL" != "dev" ] && [ "$PROFIL" != "prod" ]; then
    echo "Usage : $0 dev|prod" >&2
    exit 1
fi

VMID=$(pvesh get /cluster/nextid)
if [ "$PROFIL" = "dev" ]; then
    HOSTNAME="strapontin-dev"
    IP="192.168.20.78/24"
    MAC="02:00:00:00:00:14"
else
    HOSTNAME="strapontin"
    IP="192.168.20.79/24"
    MAC="02:00:00:00:00:13"
fi
GW="192.168.20.1"
BRIDGE="vmbr0"
VLAN_TAG="20"
TEMPLATE_STORAGE="local"
DISK_STORAGE="local-lvm"
DISK="20"
MEMORY="3072"
SWAP="512"
CORES="2"
APP_DIR="/opt/strapontin"
ENV_DIR="/etc/opt/strapontin"
ENV_FILE="$ENV_DIR/strapontin.env"
SAUVEGARDES_DIR="/var/opt/strapontin/sauvegardes"
DEPOT_SCRIPTS="$(cd "$(dirname "$0")" && pwd)"
APP_USER="strapontin"
DB_NAME="strapontin"
JAVA_VERSION="27"
PG_VERSION="19"
# Empreintes des clés de dépôt APT : adoptium.net/installation/gpg-verification, et clé
# ACCC4CF8 de apt.postgresql.org (empreinte lue sur la clé téléchargée, identifiant court officiel).
EMPREINTE_CLE_ADOPTIUM="3B04D753C9050D9A5D343F39843C48A565F8F04B"
EMPREINTE_CLE_POSTGRESQL="B97B0AFCAA1A47F044F244A07FCC7D46ACCC4CF8"
NAS_MOUNT_PATH="/mnt/synology/backup/Strapontin"

echo "=== Provisionnement LXC $VMID ($HOSTNAME) — stack Java v2.0.0 ==="

# ---------------------------------------------------------------
# Clé SSH développeur
# ---------------------------------------------------------------

printf "Clé SSH publique du Mac (contenu de ~/.ssh/id_*.pub) : "
read -r DEV_SSH_KEY
echo ""

if [ -z "$DEV_SSH_KEY" ]; then
    echo "ERREUR : clé SSH requise" >&2
    exit 1
fi

# La clé est écrite dans une commande exécutée en root dans le LXC : une clé publique ne contient
# ni apostrophe, ni guillemet, ni caractère d'expansion du shell.
case "$DEV_SSH_KEY" in
    ssh-* | ecdsa-* | sk-*) ;;
    *)
        echo "ERREUR : ce n'est pas une clé SSH publique" >&2
        exit 1
        ;;
esac
case "$DEV_SSH_KEY" in
    *\'* | *\"* | *\`* | *\$* | *\\*)
        echo "ERREUR : la clé SSH contient un caractère interdit" >&2
        exit 1
        ;;
esac

DB_PASSWORD=$(openssl rand -hex 16)

printf "APP_CONFIG_SECRET (laisser vide pour en générer un nouveau) : "
read -rs APP_CONFIG_SECRET
echo ""

if [ -z "$APP_CONFIG_SECRET" ]; then
    APP_CONFIG_SECRET=$(openssl rand -hex 32)
    # Jamais affiché : un journal de terminal le conserverait.
    echo "APP_CONFIG_SECRET généré automatiquement."
    echo "  --> Relevez-le dans le fichier d'environnement du LXC (root) et conservez-le hors du"
    echo "      serveur : il restaure les app_config chiffrées."
fi

# Secret partagé protégeant l'endpoint interne /api/interne/backup-statut.
BACKUP_INTERNAL_SECRET=$(openssl rand -hex 32)

# Secret partagé protégeant l'endpoint interne /api/interne/integrite-statut.
INTEGRITY_INTERNAL_SECRET=$(openssl rand -hex 32)

# ---------------------------------------------------------------
# 1. Template Debian 13
# ---------------------------------------------------------------

echo "[1] Résolution du template Debian 13..."
pveam update > /dev/null
TEMPLATE=$(pveam available --section system \
    | awk '{print $2}' \
    | grep "^debian-13-standard" \
    | sort -V \
    | tail -1)

if [ -z "$TEMPLATE" ]; then
    echo "ERREUR : aucun template debian-13 disponible" >&2
    exit 1
fi

TEMPLATE_PATH="/var/lib/vz/template/cache/$TEMPLATE"
if [ ! -f "$TEMPLATE_PATH" ]; then
    echo "[1] Téléchargement : $TEMPLATE"
    pveam download "$TEMPLATE_STORAGE" "$TEMPLATE"
else
    echo "[1] Template déjà présent : $TEMPLATE"
fi

# ---------------------------------------------------------------
# 2. Création du LXC
# ---------------------------------------------------------------

echo "[2] Création du conteneur LXC $VMID..."
pct create "$VMID" "$TEMPLATE_PATH" \
    --hostname "$HOSTNAME" \
    --cores "$CORES" \
    --memory "$MEMORY" \
    --swap "$SWAP" \
    --rootfs "$DISK_STORAGE:$DISK" \
    --net0 "name=eth0,bridge=$BRIDGE,tag=$VLAN_TAG,hwaddr=$MAC,ip=$IP,gw=$GW,ip6=auto" \
    --unprivileged 1 \
    --features nesting=1 \
    --ostype debian \
    --onboot "$([ "$PROFIL" = "prod" ] && echo 1 || echo 0)" \
    --start 0

# Les deux environnements montent le NAS : leurs sauvegardes portent un préfixe distinct
# (strapontin-dev_, strapontin-prod_) ; le dev ne lance la sienne qu'à la demande.
echo "[2] Montage NAS /mnt/backup..."
pct set "$VMID" --mp0 "$NAS_MOUNT_PATH,mp=/mnt/backup"

echo "[2] Protection contre la suppression accidentelle..."
pct set "$VMID" --protection 1

# ---------------------------------------------------------------
# 3. Démarrage
# ---------------------------------------------------------------

echo "[3] Démarrage du LXC..."
pct start "$VMID"
sleep 5

# ---------------------------------------------------------------
# 4. Système de base
# ---------------------------------------------------------------

echo "[4] Locale, fuseau horaire, journald..."
pct exec "$VMID" -- bash -c "
    export LC_ALL=C LANG=C DEBIAN_FRONTEND=noninteractive
    echo 'fr_FR.UTF-8 UTF-8' >> /etc/locale.gen
    echo 'en_US.UTF-8 UTF-8' >> /etc/locale.gen
    locale-gen
    update-locale LANG=fr_FR.UTF-8 LC_ALL=fr_FR.UTF-8
    ln -sf /usr/share/zoneinfo/Europe/Paris /etc/localtime
    echo 'Europe/Paris' > /etc/timezone
    printf 'LANG=fr_FR.UTF-8\nLC_ALL=fr_FR.UTF-8\n' > /etc/environment
"

echo "[4] Autologin root sur console Proxmox..."
pct exec "$VMID" -- bash -c "
    OVERRIDE=/etc/systemd/system/container-getty@1.service.d/override.conf
    mkdir -p \"\$(dirname \"\$OVERRIDE\")\"
    printf '[Service]\nExecStart=\nExecStart=-/sbin/agetty --autologin root --noclear --keep-baud tty%%I 115200,38400,9600 \$TERM\n' > \"\$OVERRIDE\"
    systemctl daemon-reload
"

echo "[4] Dépendances de base..."
pct exec "$VMID" -- bash -c "
    export LC_ALL=C LANG=C DEBIAN_FRONTEND=noninteractive
    apt-get update -qq
    apt-get upgrade -y -qq
    apt-get install -y \
        curl wget gnupg2 ca-certificates lsb-release \
        unattended-upgrades
"

echo "[4] Nettoyage systemd (Debian 13 LXC)..."
pct exec "$VMID" -- bash -c "
    systemctl mask ssh.socket
    systemctl mask systemd-networkd systemd-networkd.socket
"

echo "[4] Mises à jour automatiques (sécurité uniquement)..."
pct exec "$VMID" -- bash -c "
    printf 'APT::Periodic::Update-Package-Lists \"1\";\nAPT::Periodic::Unattended-Upgrade \"1\";\nAPT::Periodic::AutocleanInterval \"7\";\n' \
        > /etc/apt/apt.conf.d/20auto-upgrades
    cat > /etc/apt/apt.conf.d/51strapontin-upgrades << 'APT_CONF'
Unattended-Upgrade::Allowed-Origins {
    \"\${distro_id}:\${distro_codename}-security\";
};
Unattended-Upgrade::Package-Blacklist {
    \"postgresql-*\";
    \"temurin-*\";
};
Unattended-Upgrade::Automatic-Reboot \"false\";
APT_CONF
"

# ---------------------------------------------------------------
# 5. Java (Adoptium Temurin)
# ---------------------------------------------------------------

echo "[5] Installation Java $JAVA_VERSION (Adoptium Temurin)..."
pct exec "$VMID" -- bash -c "
    export LC_ALL=C LANG=C DEBIAN_FRONTEND=noninteractive
    wget -qO /usr/share/keyrings/adoptium.asc \
        https://packages.adoptium.net/artifactory/api/gpg/key/public
    gpg --show-keys --with-colons /usr/share/keyrings/adoptium.asc \
        | awk -F: '\$1==\"pub\" {n++} \$1==\"fpr\" && !f {f=\$10} END {exit !(n==1 && f==\"$EMPREINTE_CLE_ADOPTIUM\")}' \
        || { echo \"Empreinte inattendue pour la clé Adoptium : installation refusée\" >&2; exit 1; }
    CODENAME=\$(lsb_release -cs)
    echo \"deb [signed-by=/usr/share/keyrings/adoptium.asc] https://packages.adoptium.net/artifactory/deb \${CODENAME} main\" \
        > /etc/apt/sources.list.d/adoptium.list
    apt-get update -qq
    apt-get install -y temurin-${JAVA_VERSION}-jdk
    java -version
"

# ---------------------------------------------------------------
# 6. PostgreSQL 19
# ---------------------------------------------------------------

echo "[6] Installation PostgreSQL $PG_VERSION..."
pct exec "$VMID" -- bash -c "
    export LC_ALL=C LANG=C DEBIAN_FRONTEND=noninteractive
    CODENAME=\$(lsb_release -cs)
    curl -fsSL https://www.postgresql.org/media/keys/ACCC4CF8.asc > /tmp/postgresql.asc
    gpg --show-keys --with-colons /tmp/postgresql.asc \
        | awk -F: '\$1==\"pub\" {n++} \$1==\"fpr\" && !f {f=\$10} END {exit !(n==1 && f==\"$EMPREINTE_CLE_POSTGRESQL\")}' \
        || { echo \"Empreinte inattendue pour la clé PostgreSQL : installation refusée\" >&2; exit 1; }
    gpg --dearmor -o /usr/share/keyrings/postgresql.gpg < /tmp/postgresql.asc
    rm -f /tmp/postgresql.asc
    echo \"deb [signed-by=/usr/share/keyrings/postgresql.gpg] https://apt.postgresql.org/pub/repos/apt \${CODENAME}-pgdg main\" \
        > /etc/apt/sources.list.d/pgdg.list
    apt-get update -qq
    apt-get install -y postgresql-${PG_VERSION}
    systemctl enable postgresql
"

echo "[6] Création de la base $DB_NAME + extensions..."
pct exec "$VMID" -- bash -c "systemctl start postgresql; sleep 2"
# Le mot de passe passe par l'entrée standard, jamais en argument d'un processus.
# Rejouable : un rôle déjà là reçoit le mot de passe écrit ensuite dans le fichier d'environnement.
printf "SELECT 'CREATE ROLE %s LOGIN' WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '%s') \\\\gexec\nALTER ROLE %s WITH PASSWORD '%s';\n" \
    "$APP_USER" "$APP_USER" "$APP_USER" "$DB_PASSWORD" \
    | pct exec "$VMID" -- su - postgres -c "psql -q -v ON_ERROR_STOP=1"
pct exec "$VMID" -- bash -c "
    su - postgres -c \"psql -Atc \\\"SELECT 1 FROM pg_database WHERE datname = '$DB_NAME'\\\"\" | grep -qx 1 \\
        || su - postgres -c \"createdb -O $APP_USER $DB_NAME\"
    su - postgres -c \"psql -d $DB_NAME -c 'CREATE EXTENSION IF NOT EXISTS unaccent;'\"
    su - postgres -c \"psql -d $DB_NAME -c '\dx'\"
"

echo "[6] Configuration pg_hba.conf..."
pct exec "$VMID" -- bash -c "
    PG_HBA=/etc/postgresql/${PG_VERSION}/main/pg_hba.conf
    echo 'host  $DB_NAME  $APP_USER  127.0.0.1/32  scram-sha-256' >> \$PG_HBA
    systemctl reload postgresql
"

# Les réglages (mémoire, délais, pg_stat_statements) sont posés plus bas par
# reglages-postgresql.sh, une fois les scripts d'exploitation livrés : une seule définition, contrôlée.

# ---------------------------------------------------------------
# 7. Utilisateur applicatif + arborescence (FHS, voir scripts/chemins.sh)
# ---------------------------------------------------------------

echo "[7] Utilisateur '$APP_USER' et répertoires..."
pct exec "$VMID" -- bash -c "
    id $APP_USER &>/dev/null || useradd --system --no-create-home --shell /usr/sbin/nologin $APP_USER
    mkdir -p $APP_DIR/application $APP_DIR/exploitation/systemd $ENV_DIR $SAUVEGARDES_DIR
    chown -R root:root $APP_DIR $ENV_DIR /var/opt/strapontin
    chmod 755 $APP_DIR $APP_DIR/application $APP_DIR/exploitation $ENV_DIR
    chmod 700 $SAUVEGARDES_DIR
"

echo "[7] Scripts d'exploitation, unités systemd et configuration AIDE (liste : liste-exploitation.txt)..."
LISTE_EXPLOITATION=$(grep -v '^[[:space:]]*#' "$DEPOT_SCRIPTS/liste-exploitation.txt" | grep -v '^[[:space:]]*$')
MANIFESTE_TMP=$(mktemp)
(
    cd "$DEPOT_SCRIPTS"
    for fichier in $LISTE_EXPLOITATION aide.conf systemd/*; do sha256sum "$fichier"; done
) > "$MANIFESTE_TMP"
for fichier in $LISTE_EXPLOITATION aide.conf; do
    pct push "$VMID" "$DEPOT_SCRIPTS/$fichier" "$APP_DIR/exploitation/$fichier"
done
for unite in "$DEPOT_SCRIPTS"/systemd/*; do
    pct push "$VMID" "$unite" "$APP_DIR/exploitation/systemd/$(basename "$unite")"
done
pct push "$VMID" "$MANIFESTE_TMP" "$APP_DIR/exploitation/MANIFESTE.sha256"
rm -f "$MANIFESTE_TMP"
pct exec "$VMID" -- bash -c "
    chmod 755 $APP_DIR/exploitation/*.sh
    cd $APP_DIR/exploitation && sha256sum -c --quiet MANIFESTE.sha256
    cp $APP_DIR/exploitation/systemd/* /etc/systemd/system/
"

echo "[7] Fichier d'environnement $ENV_FILE..."
# Les secrets passent par l'entrée standard, jamais en argument d'un processus.
printf '%s\n' \
    "SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/$DB_NAME" \
    "SPRING_DATASOURCE_USERNAME=$APP_USER" \
    "SPRING_DATASOURCE_PASSWORD=$DB_PASSWORD" \
    "APP_CONFIG_SECRET=$APP_CONFIG_SECRET" \
    "BACKUP_INTERNAL_SECRET=$BACKUP_INTERNAL_SECRET" \
    "INTEGRITY_INTERNAL_SECRET=$INTEGRITY_INTERNAL_SECRET" \
    "SPRING_PROFILES_ACTIVE=$PROFIL" \
    ${RESEAU_IPV6:+"RESEAU_IPV6=$RESEAU_IPV6"} \
    ${PROXY_INVERSE_IPV6:+"PROXY_INVERSE_IPV6=$PROXY_INVERSE_IPV6"} \
    | pct exec "$VMID" -- bash -c "umask 077; cat > $ENV_FILE; chown root:root $ENV_FILE; chmod 600 $ENV_FILE"

echo "[7] Rôles PostgreSQL (schéma aux migrations, données à l'application)..."
pct exec "$VMID" -- bash "$APP_DIR/exploitation/separer-roles.sh"

echo "[7] Mise à jour depuis l'administration (dossiers, secret, minuterie)..."
pct exec "$VMID" -- bash "$APP_DIR/exploitation/preparer-mise-a-jour.sh"

echo "[7] Contrôle d'intégrité AIDE..."
# Le paquet Debian aide embarque son propre timer (dailyaidecheck.timer, scan complet de l'OS +
# alerte par mail local root, jamais lu sur cette infra) et l'active automatiquement à
# l'installation — désactivé au profit du timer/périmètre dédiés (aide.conf du dépôt, redondant
# sinon : deux mécanismes de contrôle d'intégrité indépendants sur la même base AIDE).
pct exec "$VMID" -- bash -c "
    export LC_ALL=C LANG=C DEBIAN_FRONTEND=noninteractive
    apt-get install -y -qq aide
    systemctl disable --now dailyaidecheck.timer
    systemctl mask dailyaidecheck.timer
    mkdir -p /etc/aide /var/lib/aide
    cp $APP_DIR/exploitation/aide.conf /etc/aide/aide.conf
    aide --config=/etc/aide/aide.conf --init
    mv /var/lib/aide/aide.db.new /var/lib/aide/aide.db
"

# La sauvegarde NAS quotidienne n'est planifiée qu'en prod : sur le dev, ses minuteries
# rattrapent un passage manqué à chaque démarrage (Persistent=true) ; elle se lance à la
# demande (systemctl start strapontin-backup.service).
MINUTERIES="strapontin-backup-local.timer strapontin-integrity.timer strapontin-controle-systeme.timer"
[ "$PROFIL" = "prod" ] && MINUTERIES="strapontin-backup.timer $MINUTERIES"
pct exec "$VMID" -- bash -c "systemctl daemon-reload && systemctl enable strapontin-web strapontin-worker $MINUTERIES && systemctl start $MINUTERIES"

# ---------------------------------------------------------------
# 8. SSH développeur
# ---------------------------------------------------------------

echo "[8] Clé SSH développeur..."
pct exec "$VMID" -- bash -c "
    mkdir -p /root/.ssh
    echo '$DEV_SSH_KEY' >> /root/.ssh/authorized_keys
    chmod 700 /root/.ssh
    chmod 600 /root/.ssh/authorized_keys
"

echo "[8] Réglages PostgreSQL (une seule définition, contrôlée)..."
pct exec "$VMID" -- bash "$APP_DIR/exploitation/reglages-postgresql.sh" appliquer

# Après la clé SSH : le mot de passe est refusé ensuite, une clé absente fermerait l'accès.
echo "[8] Accès réseau : sshd, fail2ban, nftables..."
pct exec "$VMID" -- bash "$APP_DIR/exploitation/durcissement-acces.sh" appliquer
echo "[8] Rétention des journaux (journald 1 Go, 90 jours)..."
pct exec "$VMID" -- bash "$APP_DIR/exploitation/retention-journaux.sh" appliquer

# ---------------------------------------------------------------
# 9. Vérifications finales
# ---------------------------------------------------------------

echo "[9] Vérifications..."
pct exec "$VMID" -- bash -c "
    echo '--- Java ---'
    java -version 2>&1
    echo '--- PostgreSQL ---'
    su -c \"psql -d $DB_NAME -c 'SELECT version();'\" postgres
    su -c \"psql -d $DB_NAME -c 'SELECT extname FROM pg_extension ORDER BY extname;'\" postgres
"

LIBRE=$(pct exec "$VMID" -- df /opt --output=avail -m | tail -1 | tr -d ' ')
if [ "$LIBRE" -lt 2048 ]; then
    echo "  [ECHEC] Espace disque insuffisant : ${LIBRE} Mo (minimum 2048)" >&2
    exit 1
else
    echo "  [OK]    Espace disque : ${LIBRE} Mo"
fi

if pct exec "$VMID" -- mountpoint -q /mnt/backup 2>/dev/null; then
    echo "  [OK]    NAS /mnt/backup monté"
else
    echo "  [ECHEC] NAS /mnt/backup non monté" >&2
    exit 1
fi

echo ""
echo "================================================================"
echo "  LXC $VMID ($PROFIL) provisionné avec succès."
echo ""
echo "  environnement : $ENV_FILE (root, 600)"
echo ""
echo "  Étapes suivantes :"
echo "  1. cd front && npm run build && cd .."
echo "     mvn -f java/pom.xml -pl web,worker,mise-a-jour,exploitation-controle -am package"
echo "  2. scp \"\$(ls -t java/web/target/web-*.jar | grep -v '.original' | head -1)\" root@${IP%%/*}:$APP_DIR/application/web.jar.new"
echo "     scp \"\$(ls -t java/worker/target/worker-*.jar | grep -v '.original' | head -1)\" root@${IP%%/*}:$APP_DIR/application/worker.jar.new"
echo "     scp \"\$(ls -t java/mise-a-jour/target/mise-a-jour-*.jar | grep -v '.original' | head -1)\" root@${IP%%/*}:$APP_DIR/application/mise-a-jour.jar.new"
echo "     scp \"\$(ls -t java/exploitation-controle/target/exploitation-controle-*.jar | grep -v '.original' | head -1)\" root@${IP%%/*}:$APP_DIR/application/exploitation-controle.jar.new"
echo "  3. ssh root@${IP%%/*} '$APP_DIR/exploitation/update.sh'"
echo "  4. Ouvrir http://${IP%%/*}:8080/setup"
echo "================================================================"
