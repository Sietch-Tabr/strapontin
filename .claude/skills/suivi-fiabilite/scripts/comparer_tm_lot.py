#!/usr/bin/env python3
"""Volet TM de la section 8 : compare le nom des artistes d'un lot de rotation au
nom de l'attraction Ticketmaster (GET /attractions/{id}.json).

Usage :
    python3 comparer_tm_lot.py             # lot du snapshot
    python3 comparer_tm_lot.py --disjoint  # lot disjoint (subagent)

La clé TM est déchiffrée et utilisée sur le LXC prod par l'opération tm-attractions de
acces.local.sh : elle n'arrive jamais sur ce poste (ni affichée, ni écrite dans un fichier).
Cadence : 300 ms entre deux appels, côté LXC.
"""

import argparse
import re
import subprocess
import sys
import unicodedata
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # lancement possible avec python3 -I
import lot_rotation as lot


def normaliser(texte: str) -> str:
    texte = unicodedata.normalize("NFD", (texte or "").lower().replace("&", " and "))
    texte = "".join(c for c in texte if unicodedata.category(c) != "Mn")
    return re.sub(r"[^a-z0-9]+", " ", texte).strip()


def identifiants_tm(noms: list[str]) -> list[tuple[str, str]]:
    liste = ",".join("'" + nom.replace("'", "''") + "'" for nom in noms)
    sortie = lot.executer_sql(
        "select a.nom, s.identifiant_externe from artistes a join artiste_sources s on s.artiste_id = a.id "
        f"where s.source = 'ticketmaster' and a.nom in ({liste}) order by 1;\n"
    )
    return [(c[0], c[1]) for c in lot.lignes_psql(sortie) if len(c) == 2 and c[1]]


def noms_attractions(identifiants: list[str]) -> dict[str, str]:
    """Nom Ticketmaster de chaque attraction, lu sur le LXC (une seule connexion)."""
    resultat = subprocess.run(
        [str(lot.ACCES), "prod", "tm-attractions", *identifiants],
        capture_output=True,
        text=True,
        timeout=60 + 2 * len(identifiants),
        stdin=subprocess.DEVNULL,
        check=False,
    )
    if resultat.returncode != 0:
        raise SystemExit(f"tm-attractions a échoué : {resultat.stderr.strip()[:200]}")
    noms = {}
    for ligne in resultat.stdout.splitlines():
        identifiant, _, nom = ligne.partition("|")
        noms[identifiant] = nom
    return noms


def main() -> None:
    parseur = argparse.ArgumentParser(description=(__doc__ or "").splitlines()[0])
    parseur.add_argument(
        "--disjoint",
        action="store_true",
        help="comparer le lot suivant celui du snapshot",
    )
    arguments = parseur.parse_args()
    lignes = (
        lot.lot_disjoint("artistes")
        if arguments.disjoint
        else lot.lot_snapshot("artistes")
    )
    noms = [c[1] for c in lignes if len(c) >= 2]
    paires = identifiants_tm(noms)
    print(f"{len(paires)} artistes avec identifiant TM sur {len(noms)}")
    noms_tm = noms_attractions([identifiant for _, identifiant in paires]) if paires else {}
    for nom, identifiant in paires:
        nom_tm = noms_tm.get(identifiant, "absent de la réponse")
        etat = "OK " if normaliser(nom_tm) == normaliser(nom) else "A VOIR "
        print(f"{etat}{nom} | {identifiant} | TM={nom_tm}")


if __name__ == "__main__":
    main()
