#!/usr/bin/env python3
"""Sections 2, 3 et 4 du suivi : santé applicative, système, Nginx et hôte sur la fenêtre du check.

Usage :
    python3 journaux_fenetre.py --borne "2026-12-14 23:27"

Tout passe par l'opération « lire » de acces.local.sh (liste blanche, aucune écriture).
Sortie : redémarrages et jars, ERROR et échecs de job, WARN groupés par message, warnings du
système, OOM, tentatives SSH, disque, sauvegardes, statuts Nginx, hôte. Lecture seule.
"""

import argparse
import collections
import re
import subprocess
import sys
from datetime import datetime, timedelta
from pathlib import Path

ACCES = Path(__file__).resolve().parents[3] / "scripts" / "acces.local.sh"
MOIS = (
    "Jan",
    "Feb",
    "Mar",
    "Apr",
    "May",
    "Jun",
    "Jul",
    "Aug",
    "Sep",
    "Oct",
    "Nov",
    "Dec",
)
LIGNE_NGINX = re.compile(
    r"\] - (\S+) (\S+) - (\S+) https? (\S+) \"([^\"]*)\" \[Client ([^\]]+)\]"
)


def lire(cible: str, commande: str) -> str:
    resultat = subprocess.run(
        [str(ACCES), cible, "lire", commande],
        capture_output=True,
        text=True,
        timeout=120,
        stdin=subprocess.DEVNULL,
        check=False,
    )
    if resultat.returncode not in (0, 1):  # grep sans correspondance rend 1
        return f"(erreur {resultat.returncode} : {resultat.stderr.strip()[:200]})"
    return resultat.stdout


JOURNAL_NGINX = "/data/logs/proxy-host-26_access.log"


def titre(texte: str) -> None:
    print(f"\n=== {texte}")


def nginx(borne: datetime) -> None:
    titre("Nginx (statuts, IP, POST) sur la fenêtre")
    statuts: collections.Counter[str] = collections.Counter()
    ips: collections.Counter[str] = collections.Counter()
    cinq_xx: list[str] = []
    posts: list[str] = []
    jour = borne.date()
    while jour <= datetime.now().date():
        motif = f"{jour.day:02d}/{MOIS[jour.month - 1]}/{jour.year}"
        sortie = lire(
            "hote",
            # La fenêtre peut chevaucher la rotation : journal précédent compressé, puis courant.
            f"pct exec 100 -- zcat -f {JOURNAL_NGINX}.1.gz {JOURNAL_NGINX} | grep -h '{motif}'",
        )
        for ligne in sortie.splitlines():
            m = LIGNE_NGINX.search(ligne)
            horodatage = re.match(r"\[(\d\d)/(\w{3})/(\d{4}):(\d\d):(\d\d):(\d\d)", ligne)
            if not m or not horodatage:
                continue
            jour_ligne, mois, annee, heure, minute, seconde = horodatage.groups()
            if datetime(
                int(annee), MOIS.index(mois) + 1, int(jour_ligne), int(heure), int(minute), int(seconde)
            ) < borne:
                continue
            statut = m.group(2) if m.group(1) == "-" else m.group(1)
            statuts[statut] += 1
            ips[m.group(6)] += 1
            if statut.startswith("5"):
                cinq_xx.append(ligne[:160])
            if m.group(3) == "POST":
                posts.append(f"{m.group(6)} {m.group(5)} -> {statut}")
        jour += timedelta(days=1)
    print("statuts :", dict(statuts), "| 5xx :", len(cinq_xx))
    print("IP les plus actives :", ips.most_common(5))
    for ligne in cinq_xx[:5]:
        print("  5xx", ligne)
    for ligne in posts[:10]:
        print("  POST", ligne)


def main() -> None:
    parseur = argparse.ArgumentParser(description=(__doc__ or "").splitlines()[0])
    parseur.add_argument(
        "--borne", required=True, help="AAAA-MM-JJ HH:MM (heure de Paris)"
    )
    arguments = parseur.parse_args()
    borne = datetime.strptime(arguments.borne, "%Y-%m-%d %H:%M")
    since = f"'{arguments.borne}'"
    services = "-u strapontin-web -u strapontin-worker"

    titre("Section 2 : redémarrages")
    print(
        lire(
            "prod",
            f"journalctl {services} --since {since} --no-pager | grep -iE 'Stopping strapontin|Started strapontin|Starting strapontin'",
        )
        or "aucun redémarrage"
    )
    titre("Jars déployés")
    print(lire("prod", "ls -la /opt/strapontin/application/"))
    titre("ERROR applicatifs (toute ligne, jamais filtrée)")
    print(
        lire(
            "prod",
            f"journalctl {services} --since {since} --no-pager | grep -E ' ERROR '",
        )
        or "0"
    )
    titre("Échecs de job")
    print(
        lire(
            "prod",
            f"journalctl {services} --since {since} --no-pager | grep -iE 'JobExecutionException|job.*échoué'",
        )
        or "0"
    )
    titre("WARN groupés par message")
    warns = lire(
        "prod", f"journalctl {services} --since {since} --no-pager | grep -E ' WARN '"
    )
    groupes: collections.Counter[str] = collections.Counter()
    for ligne in warns.splitlines():
        message = ligne.split(" — ", 1)[-1]
        groupes[re.sub(r"\d+", "N", message)[:120]] += 1
    for message, nombre in groupes.most_common():
        print(f"{nombre:4d} x {message}")
    if not groupes:
        print("0")

    titre("Section 3 : warnings système du LXC (priorité warning et au-dessus)")
    print(
        lire("prod", f"journalctl --no-pager --since {since} -p warning | cut -c1-220")
        or "0"
    )
    titre("OOM")
    print(
        lire(
            "prod",
            f"journalctl --no-pager --since {since} | grep -iE 'out of memory|oom-kill|killed process'",
        )
        or "0"
    )
    titre("SSH refusés")
    print(
        lire(
            "prod",
            f"journalctl -u ssh --no-pager --since {since} | grep -iE 'Failed password|Invalid user|authentication failure'",
        )
        or "0"
    )
    titre("Disque et sauvegardes")
    print(lire("prod", "df -h / | tail -1"))
    print(lire("prod", "systemctl list-timers 'strapontin-backup*' --no-pager"))
    nginx(borne)
    titre("Hôte Proxmox")
    print(lire("hote", "uptime"))
    print(lire("hote", "free -h | head -2"))
    print(
        lire("hote", f"journalctl --no-pager --since {since} -p warning | cut -c1-200")
        or "0"
    )


if __name__ == "__main__":
    sys.exit(main())
