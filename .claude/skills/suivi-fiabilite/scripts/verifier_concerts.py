#!/usr/bin/env python3
"""Vérifie des concerts (section 9) contre l'API Eventim : le produit de chaque observation
Eventim existe-t-il encore à la date, à l'heure et dans la salle de la fiche ?

Usage :
    python3 verifier_concerts.py                 # lot de rotation du snapshot
    python3 verifier_concerts.py --disjoint      # lot suivant (subagent), curseur intact
    python3 verifier_concerts.py --ids 7a4c2c61 59db4099   # préfixes d'identifiants (tirages)

Sortie : OK (produit retrouvé, date et heure identiques), ECART (retrouvé mais date, heure ou
lieu différents), ABSENT (produit introuvable à l'API : republié ou retiré, famille #1653),
TM SEUL (aucune observation Eventim : à corroborer sur le site de la salle). Lecture seule.
"""

import argparse
import datetime
import re
import sys
import unicodedata
import urllib.request
from pathlib import Path

sys.path.insert(
    0, str(Path(__file__).resolve().parent)
)  # lancement possible avec python3 -I
import eventim_produits as eventim
import lot_rotation as lot

IDENTIFIANT_PRODUIT = re.compile(r"-(\d{7,9})/?$")


def normaliser(texte: str) -> str:
    texte = (
        unicodedata.normalize("NFKD", texte or "")
        .encode("ascii", "ignore")
        .decode()
        .lower()
    )
    return re.sub(r"[^a-z0-9]+", " ", texte).strip()


def observations(identifiants: list[str]) -> dict[str, dict]:
    """Fiche et observations Eventim de chaque identifiant (complet ou préfixe de 8 caractères)."""
    filtre = " or ".join(
        f"e.id::text like '{i}%'"
        for i in identifiants
        if re.fullmatch(r"[0-9a-f-]+", i)
    )
    sortie = lot.executer_sql(
        "select e.id, e.artiste_norm, e.date, e.heure, s.nom, e.absences_consecutives, o.source, o.url "
        "from evenements e join salles s on s.id = e.salle_id "
        f"left join observations o on o.evenement_id = e.id where {filtre} order by e.id;\n"
    )
    fiches: dict[str, dict] = {}
    for c in lot.lignes_psql(sortie):
        if len(c) < 8:
            continue
        fiche = fiches.setdefault(
            c[0],
            {
                "titre": c[1],
                "date": c[2],
                "heure": c[3][:5],
                "salle": c[4],
                "absences": c[5],
                "produits": [],
                "pages": [],
            },
        )
        if c[6] == "site_salle":
            fiche["pages"].append(c[7])
        if c[6] == "eventim":
            m = IDENTIFIANT_PRODUIT.search(c[7])
            if m:
                fiche["produits"].append(m.group(1))
    return fiches


def termes(titre: str) -> list[str]:
    mots = [m for m in titre.split() if len(m) > 1]
    utiles = [m for m in mots if m not in {"and", "et", "the"}]  # le « & » du titre disparaît
    # Un compositeur est souvent vendu sous son seul nom (« antonio vivaldi » : « Vivaldi »).
    essais = [" ".join(mots)[:40], " ".join(utiles)[:40], " ".join(mots[:2]), *mots[-1:]]
    return list(dict.fromkeys(essais))


def fenetres(date: str) -> list[tuple[str, str]]:
    """Jour exact, puis jour précédent et suivant : la recherche par titre est plafonnée à
    50 résultats et un terme trop large noie le produit (faux ABSENT du 15/12/2026)."""
    jour = datetime.date.fromisoformat(date)
    un_jour = datetime.timedelta(days=1)
    return [(date, date), ((jour - un_jour).isoformat(), (jour + un_jour).isoformat())]


def chercher_produit(produit: str, titre: str, date: str) -> dict | None:
    """Cherche le produit par chaque terme dans chaque fenêtre avant de le dire absent."""
    for debut, fin in fenetres(date):
        for terme in termes(titre):
            donnees = eventim.interroger_api(terme, debut, fin)
            trouve = next((p for p in donnees["produits"] if p["id"] == produit), None)
            if trouve:
                return trouve
    return None


def lire_page_salle(fiche: dict) -> str:
    """Relit la page de la salle (source site_salle) : l'heure y figure-t-elle ?"""
    url = fiche["pages"][0]
    try:
        requete = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0"})
        with urllib.request.urlopen(requete, timeout=20) as reponse:  # noqa: S310
            texte = reponse.read().decode("utf-8", "replace")
            statut = reponse.status
    except OSError as erreur:
        return f"PAGE SALLE ILLISIBLE {url} ({type(erreur).__name__})"
    heure = fiche["heure"]
    formes = {heure, heure.replace(":", "h"), heure.replace(":00", "")}
    trouvee = any(forme in texte for forme in formes)
    etat = (
        "OK PAGE SALLE"
        if statut == 200 and trouvee
        else "ECART PAGE SALLE (heure absente)"
    )
    return f"{etat} {url} HTTP {statut}"


def verifier(identifiant: str, fiche: dict) -> str:
    resume = f"{identifiant[:8]} {fiche['titre'][:34]} {fiche['date']} {fiche['heure']} {fiche['salle'][:28]} abs {fiche['absences']}"
    if not fiche["produits"]:
        if fiche["pages"]:
            return f"{lire_page_salle(fiche)} | {resume}"
        return f"SANS EVENTIM (à corroborer au site) {resume}"
    resultats = []
    for produit in fiche["produits"]:
        trouve = chercher_produit(produit, fiche["titre"], fiche["date"])
        if not trouve:
            resultats.append(f"ABSENT {produit}")
            continue
        debut = trouve["debut"] or ""
        meme_jour = debut[:10] == fiche["date"]
        meme_heure = debut[11:16] == fiche["heure"]
        lieu = normaliser(" ".join(trouve["lieux"]))
        meme_lieu = any(
            m in lieu for m in normaliser(fiche["salle"]).split() if len(m) >= 3
        )
        etat = "OK" if meme_jour and meme_heure and meme_lieu else "ECART"
        resultats.append(
            f"{etat} {produit} {trouve['statut']} {debut[:16]} {', '.join(trouve['lieux'])[:30]}"
        )
    return f"{' ; '.join(resultats)} | {resume}"


def main() -> None:
    parseur = argparse.ArgumentParser(description=(__doc__ or "").splitlines()[0])
    parseur.add_argument(
        "--disjoint", action="store_true", help="lot suivant celui du snapshot"
    )
    parseur.add_argument("--ids", nargs="*", help="préfixes d'identifiants de fiches")
    arguments = parseur.parse_args()
    if arguments.ids:
        identifiants = arguments.ids
    else:
        lignes = (
            lot.lot_disjoint("concerts")
            if arguments.disjoint
            else lot.lot_snapshot("concerts")
        )
        identifiants = [c[0] for c in lignes if c]
    fiches = observations(identifiants)
    print(f"== concerts ({len(fiches)} fiches)", flush=True)
    compte: dict[str, int] = {}
    for identifiant, fiche in fiches.items():
        ligne = verifier(identifiant, fiche)
        print(ligne, flush=True)
        etat = ligne.split()[0] if not ligne.startswith("TM SEUL") else "TM"
        compte[etat] = compte.get(etat, 0) + 1
    print("bilan :", ", ".join(f"{k} {v}" for k, v in sorted(compte.items())))


if __name__ == "__main__":
    main()
