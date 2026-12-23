#!/bin/bash
# Essais de mvn-avec-reprise.sh avec un faux mvn : succès, refus transitoire, refus persistant,
# erreur de construction (jamais rejouée).
# Pas de -e : chaque essai compare un code de sortie sans arrêter les suivants.
set -uo pipefail

racine="$(cd "$(dirname "$0")/.." && pwd)"
script="$racine/scripts/mvn-avec-reprise.sh"
echecs=0

dossier="$(mktemp -d)"
trap 'rm -rf "$dossier"' EXIT
mkdir "$dossier/bin"
# Le faux mvn compte ses appels dans "compteur" et rejoue le scénario donné par SCENARIO :
# une liste de codes de sortie, un par appel (le dernier se répète), le 429 s'écrivant "429".
cat >"$dossier/bin/mvn" <<'FAUX'
#!/bin/bash
n=$(cat "$COMPTEUR" 2>/dev/null || echo 0)
n=$((n + 1))
echo "$n" >"$COMPTEUR"
IFS=' ' read -r -a etapes <<<"$SCENARIO"
index=$((n - 1))
[ "$index" -ge "${#etapes[@]}" ] && index=$((${#etapes[@]} - 1))
etape="${etapes[$index]}"
case "$etape" in
  0) echo "BUILD SUCCESS"; exit 0 ;;
  429) echo "Transfer failed for https://repo.maven.apache.org/x.pom 429 status code: 429, reason phrase: Too Many Requests"; exit 1 ;;
  *) echo "COMPILATION ERROR"; exit "$etape" ;;
esac
FAUX
chmod +x "$dossier/bin/mvn"

essayer() {
  intitule="$1"
  scenario="$2"
  code_attendu="$3"
  appels_attendus="$4"
  echo 0 >"$dossier/compteur"
  PATH="$dossier/bin:$PATH" COMPTEUR="$dossier/compteur" SCENARIO="$scenario" \
    ESSAIS_MAX=3 ATTENTE_BASE=0 bash "$script" -B test >"$dossier/sortie" 2>&1
  code=$?
  appels=$(cat "$dossier/compteur")
  if [ "$code" -eq "$code_attendu" ] && [ "$appels" -eq "$appels_attendus" ]; then
    echo "ok   : $intitule"
  else
    echo "ECHEC: $intitule (code $code attendu $code_attendu, appels $appels attendus $appels_attendus)"
    echecs=$((echecs + 1))
  fi
}

essayer "succès sans reprise" "0" 0 1
essayer "refus 429 puis succès" "429 0" 0 2
essayer "deux refus 429 puis succès" "429 429 0" 0 3
essayer "refus 429 persistant : abandon après 3 exécutions" "429" 1 3
if grep -q "refuse toujours" "$dossier/sortie"; then
  echo "ok   : le refus persistant est nommé dans le journal"
else
  echo "ECHEC: le refus persistant n'est pas nommé dans le journal"
  echecs=$((echecs + 1))
fi
essayer "erreur de construction : jamais rejouée, code conservé" "2" 2 1

if [ "$echecs" -gt 0 ]; then
  echo "$echecs essai(s) en échec"
  exit 1
fi
echo "tous les essais passent"
