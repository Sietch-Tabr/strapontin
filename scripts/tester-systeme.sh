#!/bin/bash
# tester-systeme.sh — contrôle, sans LXC ni PostgreSQL, les scripts qui posent et vérifient les
# réglages PostgreSQL, l'accès réseau et le retard des mises à jour. Des substituts de psql, sshd,
# nft, fail2ban-client, apt-get et curl devant le PATH rejouent les cas d'écart.
set -euo pipefail

RACINE="$(cd "$(dirname "$0")" && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
FAUX="$TMP/faux"
mkdir -p "$FAUX" "$TMP/conf.d"
export PATH="$FAUX:$PATH"
export ENV_FICHIER="$TMP/strapontin.env"
printf 'SPRING_PROFILES_ACTIVE=dev\nINTEGRITY_INTERNAL_SECRET=secret-de-test\n' > "$ENV_FICHIER"

echecs=0
verifier() { if ! "$@"; then echo "ECHEC : $*" >&2; echecs=$((echecs + 1)); fi; }
refuser() { if "$@" > /dev/null 2>&1; then echo "ECHEC (réussi à tort) : $*" >&2; echecs=$((echecs + 1)); fi; }

# --- reglages-postgresql.sh verifier -----------------------------------------------------------
cat > "$FAUX/psql" <<'FAUX_PSQL'
#!/bin/bash
sql="$*"
case "$sql" in
    *pg_settings*) echo "${FAUX_SOURCE}|${FAUX_PENDING}" ;;
    *dblink*) echo "${FAUX_DBLINK:-0}" ;;
    *pg_extension*) echo "${FAUX_EXTENSION}" ;;
    *shared_preload_libraries*) echo "pg_stat_statements" ;;
esac
FAUX_PSQL
chmod +x "$FAUX/psql"
reglages() {
    PSQL_ADMIN="$FAUX/psql" PG_VERSION=19 PG_CONF_D="$TMP/conf.d" bash "$RACINE/reglages-postgresql.sh" verifier
}
CIBLE="$TMP/conf.d/strapontin.conf"
export FAUX_SOURCE="$CIBLE" FAUX_PENDING=f FAUX_EXTENSION=1
verifier reglages
FAUX_SOURCE="/etc/postgresql/19/main/postgresql.conf" refuser reglages
FAUX_PENDING=t refuser reglages
FAUX_EXTENSION=0 refuser reglages
# dblink, inutilisée, est un écart ; appliquer la retire.
FAUX_DBLINK=1 refuser reglages
verifier grep -q 'DROP EXTENSION IF EXISTS dblink' "$RACINE/reglages-postgresql.sh"
verifier bash -c "grep -q \"shared_preload_libraries = 'pg_stat_statements'\" '$RACINE/reglages-postgresql.sh'"
# Aucun paramètre de requête n'est journalisé.
verifier bash -c "grep -q '^log_parameter_max_length = 0' '$RACINE/reglages-postgresql.sh'"

# La version du cluster se lit dans pg_lsclusters (colonnes : version, cluster, port, statut).
cat > "$FAUX/pg_lsclusters" <<'FAUX_LS'
#!/bin/bash
echo "18  main    5433 down   postgres /var/lib/postgresql/18/main /var/log/postgresql/postgresql-18-main.log"
echo "19  main    5432 online postgres /var/lib/postgresql/19/main /var/log/postgresql/postgresql-19-main.log"
FAUX_LS
chmod +x "$FAUX/pg_lsclusters"
version_lue() {
    env -u PG_VERSION -u PG_CONF_D PSQL_ADMIN="$FAUX/psql" \
        FAUX_SOURCE=/etc/postgresql/19/main/conf.d/strapontin.conf \
        bash "$RACINE/reglages-postgresql.sh" verifier
}
verifier version_lue

# --- retention-journaux.sh -----------------------------------------------------------------------
retention() {
    JOURNALD_CONF="$TMP/journald.conf" SANS_RECHARGEMENT=1 bash "$RACINE/retention-journaux.sh" "$@"
}
refuser retention verifier
verifier retention appliquer
verifier retention verifier
verifier bash -c "grep -q '^MaxRetentionSec=90day' '$TMP/journald.conf'"
printf '[Journal]\nSystemMaxUse=100M\n' > "$TMP/journald.conf"
refuser retention verifier
verifier retention appliquer
verifier retention verifier
# Les journaux de connexion de PostgreSQL font partie des réglages posés et contrôlés.
verifier bash -c "grep -q '^log_disconnections = on' '$RACINE/reglages-postgresql.sh'"

# --- durcissement-acces.sh verifier ------------------------------------------------------------
cat > "$FAUX/sshd" <<'FAUX_SSHD'
#!/bin/bash
cat "$FAUX_SSHD_SORTIE"
FAUX_SSHD
cat > "$FAUX/fail2ban-client" <<'FAUX_F2B'
#!/bin/bash
[ "${FAUX_F2B:-actif}" = "actif" ]
FAUX_F2B
cat > "$FAUX/nft" <<'FAUX_NFT'
#!/bin/bash
echo "type filter hook input priority filter; policy ${FAUX_NFT_POLITIQUE:-drop};"
# Longue sortie après la politique : un « grep -q » en fin de tube ferait échouer nft (SIGPIPE).
i=0
while [ "$i" -lt 20000 ]; do i=$((i + 1)); echo "tcp dport $i accept"; done
FAUX_NFT
chmod +x "$FAUX/sshd" "$FAUX/fail2ban-client" "$FAUX/nft"
BON="$TMP/sshd-bon.txt"
printf 'passwordauthentication no\nkbdinteractiveauthentication no\npermitrootlogin without-password\nx11forwarding no\nmaxauthtries 3\nlogingracetime 30\n' > "$BON"
MAUVAIS="$TMP/sshd-mauvais.txt"
sed 's/^passwordauthentication no/passwordauthentication yes/' "$BON" > "$MAUVAIS"
acces() { SSHD_CONF="$TMP/sshd.conf" bash "$RACINE/durcissement-acces.sh" verifier; }
export FAUX_SSHD_SORTIE="$BON"
verifier acces
FAUX_SSHD_SORTIE="$MAUVAIS" refuser acces
FAUX_F2B=inactif refuser acces
FAUX_NFT_POLITIQUE=accept refuser acces

# Règles IPv6 : mêmes ouvertures qu'en IPv4, proxy seul sur 8080 en production.
cat > "$FAUX/nft" <<'FAUX_NFT'
#!/bin/bash
cp "$3" "$FAUX_NFT_COPIE"
FAUX_NFT
export FAUX_NFT_COPIE="$TMP/nft.conf"
printf 'SPRING_PROFILES_ACTIVE=prod\nRESEAU_IPV6=2001:db8::/56\nPROXY_INVERSE_IPV6=2001:db8:0:20:0:0:0:98\n' \
    > "$TMP/acces.env"
regles() { ENV_FICHIER="$TMP/acces.env" bash "$RACINE/durcissement-acces.sh" tester; }
verifier regles
verifier grep -q 'tcp dport 22 ip6 saddr { fc00::/7, fe80::/10, 2001:db8::/56 } accept' "$FAUX_NFT_COPIE"
verifier grep -q 'tcp dport 8080 ip6 saddr 2001:db8:0:20:0:0:0:98 accept' "$FAUX_NFT_COPIE"
printf 'SPRING_PROFILES_ACTIVE=prod\n' > "$TMP/acces.env"
verifier regles
refuser grep -q 'dport 8080 ip6' "$FAUX_NFT_COPIE"
printf 'PROXY_INVERSE_IPV6=2001:db8::98\n' >> "$TMP/acces.env"
refuser regles
printf 'SPRING_PROFILES_ACTIVE=prod\nRESEAU_IPV6=::/0\n' > "$TMP/acces.env"
refuser regles

# --- controle-systeme.sh -----------------------------------------------------------------------
LIVRAISON="$TMP/exploitation"
mkdir -p "$LIVRAISON"
cp "$RACINE/chemins.sh" "$RACINE/controle-systeme.sh" "$LIVRAISON/"
printf '#!/bin/bash\nexit 0\n' > "$LIVRAISON/reglages-postgresql.sh"
printf '#!/bin/bash\nexit 0\n' > "$LIVRAISON/durcissement-acces.sh"
printf '#!/bin/bash\nexit 0\n' > "$LIVRAISON/retention-journaux.sh"
cat > "$FAUX/apt-get" <<'FAUX_APT'
#!/bin/bash
i=0
while [ "$i" -lt "${FAUX_PAQUETS:-0}" ]; do i=$((i + 1)); echo "Inst paquet$i [1] (2 Debian)"; done
FAUX_APT
cat > "$FAUX/curl" <<'FAUX_CURL'
#!/bin/bash
echo "$*" >> "$FAUX_ARGV"
echo "$*" >> "$FAUX_APPELS"
while [ $# -gt 0 ]; do [ "$1" != "-K" ] || cat "$2" >> "$FAUX_APPELS"; shift; done
FAUX_CURL
chmod +x "$FAUX/apt-get" "$FAUX/curl"
export FAUX_APPELS="$TMP/appels.txt"
export FAUX_ARGV="$TMP/arguments.txt"
: > "$FAUX_ARGV"
export ETAT_RETARD="$TMP/retard"
controle() { bash "$LIVRAISON/controle-systeme.sh"; }
export MEMINFO="$TMP/meminfo"
memoire() { printf 'MemAvailable: 2097152 kB\nSwapTotal: 524288 kB\nSwapFree: %s kB\n' "$1" > "$MEMINFO"; }
memoire 524288

: > "$FAUX_APPELS"; rm -f "$ETAT_RETARD"
FAUX_PAQUETS=0 verifier controle
verifier test ! -s "$FAUX_APPELS"
# Swap : sous le seuil, rien ; au-delà, l'écart donne la mémoire disponible.
memoire 420000
FAUX_PAQUETS=0 verifier controle
verifier test ! -s "$FAUX_APPELS"
memoire 262144
FAUX_PAQUETS=0 verifier controle
verifier grep -q 'swap : 256 Mo utilisés (seuil 128), 2048 Mo de mémoire disponible' "$FAUX_APPELS"
memoire 524288
# Un apt en échec est signalé et n'efface pas l'ancienneté du retard.
cp "$FAUX/apt-get" "$TMP/apt-get.sain"
printf '#!/bin/bash\necho "E: dépendances cassées" >&2\nexit 100\n' > "$FAUX/apt-get"
: > "$FAUX_APPELS"; echo 1 > "$ETAT_RETARD"
controle > /dev/null 2>&1 || true
verifier test -s "$FAUX_APPELS"
verifier test -e "$ETAT_RETARD"
cp "$TMP/apt-get.sain" "$FAUX/apt-get"
: > "$FAUX_APPELS"; rm -f "$ETAT_RETARD"
# Des paquets en attente depuis peu ne sont pas un retard.
FAUX_PAQUETS=3 verifier controle
verifier test ! -s "$FAUX_APPELS"
# En attente depuis plus de quatorze jours : écart signalé à l'application.
echo "$(( $(date +%s) - 20 * 86400 ))" > "$ETAT_RETARD"
FAUX_PAQUETS=3 verifier controle
verifier grep -q 'statut=ecart_systeme' "$FAUX_APPELS"
verifier grep -q 'Authorization: Bearer secret-de-test' "$FAUX_APPELS"
# Le secret n'est jamais un argument de curl.
refuser grep -q 'secret-de-test' "$FAUX_ARGV"
# Sauvegardes du NAS : dossier 700 et fichiers 600 sans écart, un fichier ouvert ou un dossier
# ouvert est signalé.
export SAUVEGARDES_NAS="$TMP/nas"
mkdir -p "$SAUVEGARDES_NAS/dev"
chmod 700 "$SAUVEGARDES_NAS/dev"
: > "$SAUVEGARDES_NAS/dev/strapontin-dev_20261201_000000.sql.gz"
chmod 600 "$SAUVEGARDES_NAS/dev/strapontin-dev_20261201_000000.sql.gz"
: > "$FAUX_APPELS"; rm -f "$ETAT_RETARD"
FAUX_PAQUETS=0 verifier controle
verifier test ! -s "$FAUX_APPELS"
chmod 644 "$SAUVEGARDES_NAS/dev/strapontin-dev_20261201_000000.sql.gz"
FAUX_PAQUETS=0 verifier controle
verifier grep -q '1 fichier(s) de dev lisibles' "$FAUX_APPELS"
chmod 600 "$SAUVEGARDES_NAS/dev/strapontin-dev_20261201_000000.sql.gz"
: > "$SAUVEGARDES_NAS/strapontin-dev_20261001_000000.sql.gz"
chmod 777 "$SAUVEGARDES_NAS/strapontin-dev_20261001_000000.sql.gz"
: > "$FAUX_APPELS"
FAUX_PAQUETS=0 verifier controle
verifier grep -q '1 fichier(s) de dev lisibles' "$FAUX_APPELS"
rm "$SAUVEGARDES_NAS/strapontin-dev_20261001_000000.sql.gz"
chmod 777 "$SAUVEGARDES_NAS/dev"
: > "$FAUX_APPELS"
FAUX_PAQUETS=0 verifier controle
verifier grep -q "n'est pas en 700" "$FAUX_APPELS"
chmod 700 "$SAUVEGARDES_NAS/dev"
: > "$FAUX_APPELS"
# Plus rien en attente : le compteur d'ancienneté est remis à zéro.
FAUX_PAQUETS=0 verifier controle
verifier test ! -f "$ETAT_RETARD"
# Un contrôle en écart est signalé avec ses lignes.
printf '#!/bin/bash\necho "[ECART] jit : valeur ailleurs"\nexit 1\n' > "$LIVRAISON/reglages-postgresql.sh"
: > "$FAUX_APPELS"
verifier controle
verifier grep -q 'statut=ecart_systeme' "$FAUX_APPELS"
verifier grep -q 'jit' "$FAUX_APPELS"

# --- seed-e2e.sh : la production est refusée avant tout appel distant ------------------------------
printf '#!/bin/bash\necho "$*" >> "$FAUX_APPELS_SSH"\ncat > /dev/null\ncase "$*" in *"grep -q"*) [ -z "${FAUX_PROFIL_NON_DEV:-}" ] || exit 1 ;; esac\nexit 0\n' > "$FAUX/ssh"
chmod +x "$FAUX/ssh"
export FAUX_APPELS_SSH="$TMP/appels-ssh.txt"
: > "$FAUX_APPELS_SSH"
refuser bash "$RACINE/seed-e2e.sh" root@192.168.20.79
refuser bash "$RACINE/seed-e2e.sh" root@strapontin.kwaite.fr
verifier test ! -s "$FAUX_APPELS_SSH"
verifier bash "$RACINE/seed-e2e.sh" root@192.168.20.78
# Une cible dont le profil actif n'est pas « dev » est refusée, quel que soit son nom : seule la
# lecture du profil est faite, aucune commande d'écriture n'est envoyée.
: > "$FAUX_APPELS_SSH"
FAUX_PROFIL_NON_DEV=1 refuser bash "$RACINE/seed-e2e.sh" root@alias-inconnu
verifier test "$(wc -l < "$FAUX_APPELS_SSH" | tr -d ' ')" = 1

# --- restore-test.sh : ni la prod ni un conteneur étranger ne sont détruits ------------------------
printf '#!/bin/bash\necho "$*" >> "$FAUX_APPELS_PCT"\ncase "$1" in config) echo "hostname: autre" ;; esac\nexit 0\n' > "$FAUX/pct"
printf '#!/bin/bash\nexit 1\n' > "$FAUX/vzdump"
chmod +x "$FAUX/pct" "$FAUX/vzdump"
export FAUX_APPELS_PCT="$TMP/appels-pct.txt"
: > "$FAUX_APPELS_PCT"
LXC_TEMP_ID=113 refuser bash "$RACINE/restore-test.sh"
refuser bash "$RACINE/restore-test.sh"
refuser grep -q '^destroy' "$FAUX_APPELS_PCT"

# --- restore-test.sh : la copie de la prod démarre sans réseau --------------------------------------
verifier grep -q 'ip=manual,link_down=1' "$RACINE/restore-test.sh"
verifier grep -q "pct config .* | grep -q '^net0:.\*link_down=1'" "$RACINE/restore-test.sh"

# --- en_tete_jeton : un secret ne peut pas ajouter de directive à la configuration curl ---------
jeton() { bash -c '. "$0/chemins.sh"; en_tete_jeton "$1"' "$RACINE" "$1" 2> /dev/null; }
verifier jeton 'abc123.DEF-_~+/='
refuser jeton 'abc" url = "http://pirate'
refuser jeton 'abc\'
refuser jeton ''

refuser grep -q 'ip=dhcp' "$RACINE/restore-test.sh"
# Le partage des sauvegardes de la prod n'est pas monté dans la copie.
verifier grep -q 'pct set "${LXC_TEMP_ID}" --delete "$montage"' "$RACINE/restore-test.sh"

# --- Syntaxe de tous les scripts livrés --------------------------------------------------------
for script in seed-e2e.sh reglages-postgresql.sh durcissement-acces.sh retention-journaux.sh controle-systeme.sh migrer-postgresql.sh \
    planifier-mise-a-jour-systeme.sh provision.sh update.sh; do
    verifier bash -n "$RACINE/$script"
done
# La sonde de santé de la migration passe par « localhost » : la production refuse l'actuator par IP.
verifier grep -q 'http://localhost:\$PORT_WEB_SANTE/actuator/health' "$RACINE/migrer-postgresql.sh"
refuser grep -q '127.0.0.1:\$PORT_WEB_SANTE' "$RACINE/migrer-postgresql.sh"
# La migration refuse sans sauvegarde du LXC et sans versions cohérentes.
refuser bash "$RACINE/migrer-postgresql.sh" migrer 18 19
refuser bash "$RACINE/migrer-postgresql.sh" verifier 19 18

if [ "$echecs" -ne 0 ]; then
    echo "$echecs contrôle(s) en échec" >&2
    exit 1
fi
echo "système : réglages PostgreSQL, accès réseau, retard des mises à jour"
