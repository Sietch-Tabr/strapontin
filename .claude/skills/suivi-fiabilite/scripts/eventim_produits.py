#!/usr/bin/env python3
"""Interroge l'API Eventim depuis le LXC prod (l'API refuse tout User-Agent de type
navigateur : seul curl passe) et dit si des produits existent encore.

Usage :
    python3 eventim_produits.py "brooke combe"
    python3 eventim_produits.py "nieve ella" --ids 21964618 22275856
    python3 eventim_produits.py "houle" --du 2026-11-01 --au 2027-12-31

Affiche pour chaque produit renvoyé : identifiant, nom, statut, date, lieu, et pour chaque
--ids demandé « TROUVE » ou « absent » (produit retiré, republié sous un autre identifiant
ou dans une autre salle). Lecture seule.
"""

import argparse
import base64
import json
import subprocess
import sys
from pathlib import Path

ACCES = Path(__file__).resolve().parents[3] / "scripts" / "acces.local.sh"

def interroger_api(terme: str, du: str, au: str) -> dict:
    """Recherche Eventim via l'opération api-eventim (exécutée depuis le LXC prod)."""
    if not ACCES.is_file():
        raise SystemExit(f"accès non configuré : {ACCES} introuvable")
    parametres = json.dumps({"terme": terme, "du": du, "au": au})
    # Paramètres en base64 : l'opération api-eventim n'accepte qu'un jeton sans guillemets.
    parametres_b64 = base64.b64encode(parametres.encode()).decode()
    resultat = subprocess.run(
        [str(ACCES), "prod", "api-eventim", parametres_b64],
        capture_output=True,
        text=True,
        timeout=90,
        stdin=subprocess.DEVNULL,
        check=False,
    )
    try:
        donnees = json.loads(resultat.stdout.strip().splitlines()[-1])
    except (IndexError, json.JSONDecodeError) as erreur:
        raise RuntimeError(
            f"réponse illisible : {resultat.stdout[:200]} {resultat.stderr[:200]}"
        ) from erreur
    if "erreur" in donnees:
        raise RuntimeError(f"API Eventim : {donnees['erreur']}")
    return donnees


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("terme", help="terme de recherche (artiste ou spectacle)")
    parser.add_argument(
        "--ids", nargs="*", default=[], help="identifiants de produits à retrouver"
    )
    parser.add_argument("--du", default="2026-01-01", help="date_from (AAAA-MM-JJ)")
    parser.add_argument("--au", default="2028-12-31", help="date_to (AAAA-MM-JJ)")
    args = parser.parse_args()

    if not ACCES.is_file():
        raise SystemExit(f"accès non configuré : {ACCES} introuvable")
    try:
        donnees = interroger_api(args.terme, args.du, args.au)
    except RuntimeError as erreur:
        print(erreur)
        return 1
    print(f"{donnees['total']} résultat(s) pour « {args.terme} »")
    for p in donnees["produits"]:
        print(
            f"{p['id']} | {p['nom']} | {p['statut']} | {p['debut']} | {', '.join(p['lieux'])} | ...{p['lien'][-70:]}"
        )
    renvoyes = {p["id"] for p in donnees["produits"]}
    for identifiant in args.ids:
        print(
            f"produit {identifiant} : {'TROUVE' if identifiant in renvoyes else 'absent'}"
        )
    tronque = donnees["total"] is not None and donnees["total"] > len(
        donnees["produits"]
    )
    if tronque and any(i not in renvoyes for i in args.ids):
        print(
            f"Attention : {len(donnees['produits'])} produits renvoyés sur {donnees['total']}, triés par date. "
            "Un « absent » ne prouve rien tant que --du/--au ne sont pas resserrés sur la date du concert."
        )
    return 0


if __name__ == "__main__":
    sys.exit(main())
