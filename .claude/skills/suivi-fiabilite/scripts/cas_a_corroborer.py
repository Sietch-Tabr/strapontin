#!/usr/bin/env python3
"""Liste les cas du jour qui exigent une lecture au web (site officiel de la salle d'abord).

Usage :
    python3 cas_a_corroborer.py

Trois listes : fiches à venir déjà signalées en absence (regroupées par salle), salles sans
position, tirage de 10 salles sans identifiant Wikidata portant des fiches à venir. Chaque salle indique la
page officielle déjà lue par le suivi, ou « domaine à chercher » (recherche Bing, puis Safari).
Sert de liste de travail aux passes de vérification : rien n'est à retrouver à la main.
Lecture seule.
"""

import sys
from pathlib import Path

sys.path.insert(
    0, str(Path(__file__).resolve().parent)
)  # lancement possible avec python3 -I
import domaines_salles
import lot_rotation as lot

REQUETES = {
    "Fiches à venir en absence, par salle": (
        "select s.nom, s.ville, s.dept, count(*), max(e.absences_consecutives), min(e.date), max(e.date) "
        "from evenements e join salles s on s.id = e.salle_id "
        "where e.date >= current_date and e.absences_consecutives >= 1 "
        "group by s.id order by count(*) desc;\n"
    ),
    "Salles sans position": (
        "select s.nom, s.ville, s.dept, count(e.id), 0, null, null from salles s "
        "left join evenements e on e.salle_id = s.id and e.date >= current_date "
        "where s.latitude is null group by s.id order by s.dept, s.nom;\n"
    ),
    "Salles sans Wikidata avec fiches à venir (tirage de 10)": (
        "select s.nom, s.ville, s.dept, count(e.id), 0, null, null from salles s "
        "join evenements e on e.salle_id = s.id and e.date >= current_date "
        "where s.wikidata_id is null group by s.id order by random() limit 10;\n"
    ),
}


def main() -> None:
    for titre, requete in REQUETES.items():
        lignes = [c for c in lot.lignes_psql(lot.executer_sql(requete)) if len(c) >= 4]
        print(f"== {titre} ({len(lignes)} salles)")
        for nom, ville, dept, fiches, absences, *_ in lignes:
            entree = domaines_salles.fiche_salle(nom)
            page = entree["page"] if entree else "domaine à chercher"
            lecture = (
                f" [{entree['lecture']}, horizon : {entree['horizon']}]"
                if entree
                else ""
            )
            extra = f", absences max {absences}" if absences != "0" else ""
            print(f"{nom} | {ville} {dept} | {fiches} fiches{extra} | {page}{lecture}")


if __name__ == "__main__":
    main()
