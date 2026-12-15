#!/usr/bin/env python3
"""Tirage aléatoire complémentaire de la section 9 : 5 artistes, 5 salles et 5 concerts à venir
tirés au hasard, vérifiés contre Wikidata, Deezer et l'API Eventim.

Usage :
    python3 tirages_aleatoires.py            # 5 de chaque
    python3 tirages_aleatoires.py --nombre 8

Sans lien avec le curseur de rotation, aucun snapshot. Les lignes à corroborer sur le web
(salle sans Wikidata, fiche Ticketmaster seule) sont signalées, la lecture web reste à faire.
Lecture seule.
"""

import argparse
import sys
from pathlib import Path

sys.path.insert(
    0, str(Path(__file__).resolve().parent)
)  # lancement possible avec python3 -I
import lot_rotation as lot
import verifier_concerts as concerts
import verifier_rotation as rotation


def tirer(requete: str) -> list[list[str]]:
    return lot.lignes_psql(lot.executer_sql(requete))


def main() -> None:
    parseur = argparse.ArgumentParser(description=(__doc__ or "").splitlines()[0])
    parseur.add_argument("--nombre", type=int, default=5)
    n = parseur.parse_args().nombre

    artistes = tirer(
        "select id, nom, coalesce(wikidata_id, ''), coalesce(deezer_id::text, '') "
        f"from artistes order by random() limit {n};\n"
    )
    print(f"== tirage artistes ({len(artistes)})", flush=True)
    rotation.verifier_artistes(artistes)

    salles = tirer(
        "select id, nom, ville, dept, coalesce(wikidata_id, '') "
        f"from salles order by random() limit {n};\n"
    )
    print(f"== tirage salles ({len(salles)})", flush=True)
    rotation.verifier_salles(salles)
    for ligne in salles:
        if len(ligne) >= 5 and not ligne[4]:
            print(
                f"A CORROBORER AU WEB (sans Wikidata) : {ligne[1]} | {ligne[2]} {ligne[3]}"
            )

    fiches = tirer(
        f"select id, date from evenements where date >= current_date order by random() limit {n};\n"
    )
    identifiants = [c[0] for c in fiches if c]
    print(f"== tirage concerts ({len(identifiants)})", flush=True)
    for identifiant, fiche in concerts.observations(identifiants).items():
        print(concerts.verifier(identifiant, fiche), flush=True)


if __name__ == "__main__":
    main()
