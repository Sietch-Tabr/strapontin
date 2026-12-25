#!/bin/sh
# Garde-fou du registre des constats d'un jalon : échoue tant qu'une ligne est « ouvert »,
# ou si une ligne close n'a pas de preuve. Appelé par /jalon avant le gel du code et par
# /pre-pr avant la PR. Le registre est un tableau markdown :
#   | id | source | statut | preuve |
# statut : ouvert, corrigé, ticketé, décision (écart assumé par l'utilisateur).
#
# Usage : sh scripts/verifier-registre.sh <registre.md>

set -eu

if [ "$#" -ne 1 ] || [ ! -f "$1" ]; then
  echo "usage : verifier-registre.sh <registre.md> (fichier introuvable ou absent)" >&2
  exit 2
fi

awk -F'|' '
  function nettoyer(texte) { gsub(/^[ \t]+|[ \t]+$/, "", texte); return texte }
  /^\|/ {
    id = nettoyer($2); statut = nettoyer($4); preuve = nettoyer($5)
    if (id == "id" || id ~ /^-+$/ || id == "") next
    total++
    if (statut != "corrigé" && statut != "ticketé" && statut != "décision") {
      ouverts++; print "ouvert : " id > "/dev/stderr"
    }
    else if (preuve == "") { sans_preuve++; print "sans preuve : " id > "/dev/stderr" }
  }
  END {
    if (total == 0) { print "registre vide : aucune ligne de constat" > "/dev/stderr"; exit 1 }
    printf "registre : %d constats, %d ouverts, %d sans preuve\n", total, ouverts + 0, sans_preuve + 0
    exit (ouverts + sans_preuve > 0) ? 1 : 0
  }
' "$1"
