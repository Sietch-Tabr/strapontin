#!/bin/bash
# mvn-avec-reprise.sh — lance Maven (mêmes arguments) et le relance après un refus de débit de
# Maven Central (HTTP 429), que les essais de téléchargement de MAVEN_ARGS n'ont pas absorbé.
# Une autre erreur (compilation, test, analyse) n'est jamais rejouée et garde son code de sortie.
# La commande rejouée est identique : les JARs construits ne changent pas.
#   ESSAIS_MAX   nombre total d'exécutions (3 par défaut)
#   ATTENTE_BASE secondes avant la 2e exécution, doublées ensuite (90 par défaut)
# Pas de -e : le code de sortie de mvn est lu pour décider d'une reprise.
set -uo pipefail

essais_max="${ESSAIS_MAX:-3}"
attente="${ATTENTE_BASE:-90}"
journal="$(mktemp)"
trap 'rm -f "$journal"' EXIT

essai=1
while true; do
  mvn "$@" 2>&1 | tee "$journal"
  code="${PIPESTATUS[0]}"
  if [ "$code" -eq 0 ]; then
    exit 0
  fi
  if ! grep -qiE 'status code: 429|HTTP Status: 429|Too Many Requests' "$journal"; then
    echo "ECHEC Maven (code $code) : erreur de construction, sans refus de Maven Central, aucune reprise."
    exit "$code"
  fi
  if [ "$essai" -ge "$essais_max" ]; then
    echo "::error::Maven Central refuse toujours les requêtes (HTTP 429) après $essai exécution(s)."
    exit "$code"
  fi
  echo "::warning::Maven Central a refusé les requêtes (HTTP 429), exécution $((essai + 1)) sur $essais_max dans ${attente} s."
  sleep "$attente"
  attente=$((attente * 2))
  essai=$((essai + 1))
done
