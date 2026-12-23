#!/bin/sh
# Essais de verifier-registre.sh : un registre propre passe, un constat ouvert, une ligne
# sans preuve, un registre vide et un fichier absent échouent.

set -u
dossier=$(mktemp -d)
trap 'rm -rf "$dossier"' EXIT
echec=0

attendre() {
  intitule=$1; attendu=$2; shift 2
  sh scripts/verifier-registre.sh "$@" >/dev/null 2>&1
  code=$?
  if [ "$code" -ne "$attendu" ]; then
    echo "ECHEC : $intitule (code $code, attendu $attendu)" >&2
    echec=1
  fi
}

cat > "$dossier/propre.md" <<'FIN'
| id | source | statut | preuve |
| -- | ------ | ------ | ------ |
| A1 | lot01 | corrigé | commit abc, test X vert |
| A2 | lot02 | décision | choix de l'utilisateur du 08/12 |
FIN
cat > "$dossier/ouvert.md" <<'FIN'
| id | source | statut | preuve |
| A1 | lot01 | ouvert | |
FIN
cat > "$dossier/sans-preuve.md" <<'FIN'
| id | source | statut | preuve |
| A1 | lot01 | corrigé | |
FIN
cat > "$dossier/statut-inconnu.md" <<'FIN'
| id | source | statut | preuve |
| A1 | lot01 | en cours | début de correction |
FIN
printf 'rien\n' > "$dossier/vide.md"

attendre "registre propre" 0 "$dossier/propre.md"
attendre "constat ouvert" 1 "$dossier/ouvert.md"
attendre "ligne sans preuve" 1 "$dossier/sans-preuve.md"
attendre "statut hors liste" 1 "$dossier/statut-inconnu.md"
attendre "registre vide" 1 "$dossier/vide.md"
attendre "fichier absent" 2 "$dossier/absent.md"
attendre "sans argument" 2

[ "$echec" -eq 0 ] && echo "tester-verifier-registre : 7 essais passés"
exit "$echec"
