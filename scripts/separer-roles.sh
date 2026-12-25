#!/bin/bash
# separer-roles.sh — le rôle de l'application lit et écrit les données ; la base et son schéma
# appartiennent à un rôle distinct, que seules les migrations utilisent. Sans effet si c'est déjà
# fait : appelé par provision.sh, update.sh, la restauration et la rotation des secrets (root).
set -euo pipefail

. "$(dirname "$0")/chemins.sh"

BASE=strapontin
ROLE_MIGRATION=strapontin_migration

APPLICATION="$(lire_env SPRING_DATASOURCE_USERNAME)"
if ! [[ "$APPLICATION" =~ ^[a-z_][a-z0-9_]*$ ]] || [ "$APPLICATION" = "$ROLE_MIGRATION" ]; then
    echo "[rôles] ERREUR : SPRING_DATASOURCE_USERNAME absent ou invalide dans $ENV_FICHIER" >&2
    exit 1
fi

MOT_DE_PASSE="$(lire_env SPRING_FLYWAY_PASSWORD)"
[ -n "$MOT_DE_PASSE" ] || MOT_DE_PASSE="$(od -An -N24 -tx1 /dev/urandom | tr -d ' \n')"
if ! [[ "$MOT_DE_PASSE" =~ ^[A-Za-z0-9]+$ ]]; then
    echo "[rôles] ERREUR : SPRING_FLYWAY_PASSWORD contient un caractère inattendu" >&2
    exit 1
fi

# Le SQL passe par l'entrée standard : le mot de passe ne figure pas dans les arguments.
administrer() { su - postgres -c "psql -v ON_ERROR_STOP=1 -qAt -d $BASE"; }

HBA="$(echo 'SHOW hba_file;' | administrer)"
# Vérifié avant de toucher la base : sous un bac à sable systemd, ces fichiers sont en lecture seule.
for fichier in "$ENV_FICHIER" "$HBA"; do
    if [ ! -w "$fichier" ]; then
        echo "[rôles] ERREUR : $fichier non inscriptible, rien n'est modifié" >&2
        exit 1
    fi
done

administrer <<SQL
SELECT 'CREATE ROLE $ROLE_MIGRATION LOGIN'
    WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '$ROLE_MIGRATION') \\gexec
BEGIN;
ALTER ROLE $ROLE_MIGRATION LOGIN PASSWORD '$MOT_DE_PASSE';
REASSIGN OWNED BY $APPLICATION TO $ROLE_MIGRATION;
ALTER DATABASE $BASE OWNER TO $ROLE_MIGRATION;
GRANT USAGE ON SCHEMA public TO $APPLICATION;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO $APPLICATION;
GRANT USAGE, SELECT, UPDATE ON ALL SEQUENCES IN SCHEMA public TO $APPLICATION;
ALTER DEFAULT PRIVILEGES FOR ROLE $ROLE_MIGRATION IN SCHEMA public
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO $APPLICATION;
ALTER DEFAULT PRIVILEGES FOR ROLE $ROLE_MIGRATION IN SCHEMA public
    GRANT USAGE, SELECT, UPDATE ON SEQUENCES TO $APPLICATION;
-- L'application lit l'historique des migrations, elle ne le réécrit pas.
SELECT 'REVOKE INSERT, UPDATE, DELETE ON public.flyway_schema_history FROM $APPLICATION'
    WHERE to_regclass('public.flyway_schema_history') IS NOT NULL \\gexec
COMMIT;
SQL

LIGNE="host  $BASE  $ROLE_MIGRATION  127.0.0.1/32  scram-sha-256"
if ! grep -qF "$LIGNE" "$HBA"; then
    echo "$LIGNE" >> "$HBA"
    echo 'SELECT pg_reload_conf();' | administrer > /dev/null
fi

# Posé en dernier : tant que la base n'est pas prête, les migrations gardent l'ancien compte.
[ "$(lire_env SPRING_FLYWAY_PASSWORD)" = "$MOT_DE_PASSE" ] || poser_env SPRING_FLYWAY_PASSWORD "$MOT_DE_PASSE"
[ "$(lire_env SPRING_FLYWAY_USER)" = "$ROLE_MIGRATION" ] || poser_env SPRING_FLYWAY_USER "$ROLE_MIGRATION"
echo "[rôles] base possédée par $ROLE_MIGRATION, données accessibles à $APPLICATION"
