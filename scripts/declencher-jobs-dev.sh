#!/bin/bash
set -euo pipefail

# declencher-jobs-dev.sh — déclenche des jobs Quartz sur le LXC dev, un par un (jamais en parallèle :
# Ticketmaster refuse plus de 2 jobs simultanés), et relève après chacun le journal du worker,
# `logs_admin` (warn/error) et `fetch_jobs_historique`.
#
# La boucle tourne DÉTACHÉE sur le LXC (setsid) : elle va à son terme même si le poste se met en
# veille ou perd la connexion. Le poste ne fait que suivre le journal ; il peut se rattacher.
#
# Usage :
#   bash scripts/declencher-jobs-dev.sh                       les 13 types de jobs, dans l'ordre
#   bash scripts/declencher-jobs-dev.sh purger:concerts suivi:cycles-jobs     ceux indiqués
#   bash scripts/declencher-jobs-dev.sh --suivre              se rattacher à un run en cours ou
#                                                             relire le dernier
# Variables : HOTE_DEV (défaut root@192.168.20.78), ATTENTE_MAX_S (défaut 900 par job).
# Code de sortie : nombre de jobs refusés ou dépassés (0 = tous terminés).
#
# S'appuie sur /opt/strapontin/exploitation/declencher-job.sh du LXC (déployé par /deploy-dev), qui
# calcule le jeton interne sans jamais afficher le secret : ce script ne lit pas le `.env`.
# Le LXC est à l'heure de Paris : journalctl reçoit l'heure locale sans fuseau, SQL l'heure avec
# fuseau (`journalctl --since` rejette « …+00 »). Fichiers sur le LXC, dans /run/strapontin-jobs-dev (0700, root) : journal.log
# (journal du run), fin (code final, créé en dernier), verrou.

HOTE="${HOTE_DEV:-root@192.168.20.78}"
# Dossier privé du LXC (créé en 0700 par root) : jamais de fichier à nom fixe dans /tmp.
DOSSIER="/run/strapontin-jobs-dev"
ATTENTE_MAX="${ATTENTE_MAX_S:-900}"
JOBS_PAR_DEFAUT="fetch:artistes:batch fetch:region fetch:salles:all fetch:sites-salles purger:concerts purger:salles \
purger:artistes purger:logs-admin revoquer:admins recalculer:matches notifier:digest \
reconciliation:nocturne suivi:cycles-jobs"

# Affiche le journal du run au fur et à mesure et rend le code final. Chaque lecture est une
# connexion ssh indépendante : une veille du poste ne fait que retarder la suivante.
suivre() {
  local position=0 morceau echecs=0 code
  morceau=$(mktemp)
  trap 'rm -f "$morceau"' RETURN
  while true; do
    if ssh -o ConnectTimeout=10 "$HOTE" "tail -c +$((position + 1)) $DOSSIER/journal.log 2>/dev/null" >"$morceau"; then
      echecs=0
      cat "$morceau"
      position=$((position + $(wc -c <"$morceau")))
      if code=$(ssh -o ConnectTimeout=10 "$HOTE" "cat $DOSSIER/fin 2>/dev/null") && [ -n "$code" ]; then
        # Dernière lecture : ce qui a été écrit entre la lecture et la fin.
        ssh -o ConnectTimeout=10 "$HOTE" "tail -c +$((position + 1)) $DOSSIER/journal.log" || true
        return "$code"
      fi
    else
      # Hors 255 (échec de ssh), la connexion a marché : c'est le journal qui manque.
      if [ "$?" -ne 255 ]; then
        echo "suivi : aucun run n'a été lancé sur le LXC" >&2
        return 98
      fi
      echecs=$((echecs + 1))
      if [ "$echecs" -ge 120 ]; then
        echo "suivi : LXC injoignable depuis 10 minutes (le run continue sur le LXC : --suivre)" >&2
        return 99
      fi
    fi
    sleep 5
  done
}

if [ "${1:-}" = "--suivre" ]; then
  suivre
  exit $?
fi

JOBS="${*:-$JOBS_PAR_DEFAUT}"
# ssh recompose la ligne de commande distante : la liste est protégée par printf %q, sinon seul le
# premier type de job arriverait au script.
jobs_protege=$(printf '%q' "$JOBS")

ssh -o ConnectTimeout=10 "$HOTE" "bash -s -- $ATTENTE_MAX $jobs_protege" <<'LANCEUR'
set -eu
attente_max="$1"
jobs="$2"
export DOSSIER=/run/strapontin-jobs-dev
install -d -m 0700 -o root -g root "$DOSSIER"
[ "$(stat -c '%a:%U' "$DOSSIER")" = "700:root" ] \
  || { echo "ERREUR : $DOSSIER doit appartenir à root en 0700" >&2; exit 2; }

# Un seul run à la fois : deux boucles déclencheraient des jobs en parallèle. Le verrou est pris
# tout de suite (création exclusive), avant les contrôles qui durent plusieurs secondes.
prendre_verrou() { (set -C; echo $$ > "$DOSSIER/verrou") 2>/dev/null; }
if ! prendre_verrou; then
  proprietaire=$(cat "$DOSSIER/verrou" 2>/dev/null || true)
  # Un verrou vide est en cours de création par un autre lancement : on relit un instant après.
  [ -n "$proprietaire" ] || { sleep 1; proprietaire=$(cat "$DOSSIER/verrou" 2>/dev/null || true); }
  if [ -n "$proprietaire" ] && kill -0 "$proprietaire" 2>/dev/null; then
    echo "ERREUR : un run est déjà en cours (bash scripts/declencher-jobs-dev.sh --suivre)" >&2
    exit 3
  fi
  rm -f "$DOSSIER/verrou"
  prendre_verrou || { echo "ERREUR : un autre lancement vient de prendre le verrou" >&2; exit 3; }
fi
# Un contrôle qui échoue rend le verrou ; une fois la boucle partie, c'est elle qui le tient.
trap 'rm -f "$DOSSIER/verrou"' EXIT

# Contrôles préalables : mieux vaut échouer ici qu'attendre 15 minutes par job.
declencheur=/opt/strapontin/exploitation/declencher-job.sh
[ -x "$declencheur" ] || { echo "ERREUR : $declencheur absent ou non exécutable" >&2; exit 2; }
journalctl -u strapontin-worker --since "$(date '+%Y-%m-%d %H:%M:%S')" --no-pager >/dev/null 2>&1 \
  || { echo "ERREUR : journalctl illisible pour strapontin-worker" >&2; exit 2; }
su - postgres -c "psql -d strapontin -Atc 'select 1'" >/dev/null \
  || { echo "ERREUR : base du dev injoignable" >&2; exit 2; }

cat > "$DOSSIER/boucle.sh" <<'BOUCLE'
set -u
: "${DOSSIER:?}"
attente_max="$1"
jobs="$2"
declencheur=/opt/strapontin/exploitation/declencher-job.sh
psql_dev() { su - postgres -c "psql -d strapontin -At -F ' | ' -c \"$1\""; }
echo "job | statut | durée | warn/error logs_admin | warn/error journal" > $DOSSIER/bilan.txt
anomalies=0

for job in $jobs; do
  debut_sql=$(date '+%Y-%m-%d %H:%M:%S%z')
  debut_local=$(date '+%Y-%m-%d %H:%M:%S')
  debut_s=$(date +%s)
  echo "=================== $job (début $debut_sql)"
  reponse=$("$declencheur" "$job" 2>&1 | head -3)
  echo "$reponse"
  statut="terminé"
  case "$reponse" in *déclenché*) ;; *) statut="REFUS : $reponse" ;; esac

  # Fin du job : sa ligne « <job> terminé » dans le journal du worker. Le silence du journal ne
  # prouve rien (une réconciliation peut se taire plus d'une minute) : deux jobs se chevaucheraient.
  fin="$job terminé"
  [ "$job" = "purger:concerts" ] && fin="purger:concerts-hors-perimetre terminé"
  ecoule=0
  if [ "$statut" = "terminé" ]; then
    until journalctl -u strapontin-worker --since "$debut_local" --no-pager | grep -qF "$fin"; do
      if [ "$ecoule" -ge "$attente_max" ]; then statut="DÉLAI DÉPASSÉ (${attente_max}s)"; break; fi
      sleep 3
      ecoule=$((ecoule + 3))
    done
  fi
  [ "$statut" = "terminé" ] || anomalies=$((anomalies + 1))

  echo "-- journal worker : WARN, ERROR, exceptions"
  journalctl -u strapontin-worker --since "$debut_local" --no-pager \
    | grep -E ' (WARN|ERROR) |Exception' | cut -c1-260 | head -15
  echo "-- logs_admin : warn et error"
  psql_dev "select niveau, source, left(message, 220) from logs_admin where ts >= '$debut_sql' and niveau in ('warn','error') order by ts" | head -15
  echo "-- fetch_jobs_historique"
  psql_dev "select type_job, duree_ms, nb_inseres, nb_mis_a_jour, coalesce(left(erreur,160),'-') from fetch_jobs_historique where exec_le >= '$debut_sql' order by exec_le" | head -8
  echo "-- dernières lignes du journal"
  journalctl -u strapontin-worker --since "$debut_local" --no-pager | tail -3 | cut -c1-220

  nb_logs=$(psql_dev "select count(*) from logs_admin where ts >= '$debut_sql' and niveau in ('warn','error')")
  nb_journal=$(journalctl -u strapontin-worker --since "$debut_local" --no-pager | grep -cE ' (WARN|ERROR) |Exception')
  echo "$job | $statut | $(( $(date +%s) - debut_s )) s | $nb_logs | $nb_journal" >> $DOSSIER/bilan.txt
done

echo "=================== BILAN"
column -t -s '|' $DOSSIER/bilan.txt 2>/dev/null || cat $DOSSIER/bilan.txt
echo "$anomalies" > $DOSSIER/fin
BOUCLE

rm -f $DOSSIER/fin
setsid nohup bash -c 'echo $$ > $DOSSIER/verrou; bash $DOSSIER/boucle.sh "$0" "$1"; rm -f $DOSSIER/verrou' \
  "$attente_max" "$jobs" > $DOSSIER/journal.log 2>&1 < /dev/null &
# Le verrou porte le numéro du lanceur jusqu'à ce que la boucle y écrive le sien.
for _ in $(seq 1 50); do
  [ "$(cat "$DOSSIER/verrou" 2>/dev/null)" != "$$" ] && break
  sleep 0.1
done
trap - EXIT
echo "run lancé sur le LXC (jobs : $jobs)"
LANCEUR

suivre
