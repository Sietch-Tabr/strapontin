"""Suivi des fiches maintenues à la main (evenements.maintenu_le), section 11 de SKILL.md.

Une fiche maintenue sort du flag à 50 absences et de plusieurs contrôles, sans échéance :
ce script liste celles à relire au site officiel (20 absences et plus, ou sans observation
depuis 14 jours) et garde le résultat de chaque relecture dans suivi_fiches_maintenues.json,
fichier local non versionné (données de prod).

Usage (depuis le dossier du skill) :
  python3 scripts/suivi_fiches_maintenues.py
  python3 scripts/suivi_fiches_maintenues.py --noter <préfixe d'id> --statut confirmee \
      --etat "texte lu" --source <url>
Statuts : confirmee, annulee, complet, reportee, non_verifiable.
"""

import argparse
import json
import sys
from datetime import date, timedelta
from pathlib import Path

import lot_rotation as lot

FICHIER = Path(__file__).resolve().parent / "suivi_fiches_maintenues.json"
SEUIL_ABSENCES = 20
JOURS_SANS_OBSERVATION = 14
JOURS_AVANT_RELECTURE = 14
STATUTS = ("confirmee", "annulee", "complet", "reportee", "non_verifiable")

REQUETE = """
select e.id::text, e.artiste_norm, e.date::text, coalesce(e.heure::text, ''),
       coalesce(s.nom, '?'), e.absences_consecutives,
       coalesce(max(o.updated_at)::date::text, ''),
       (select count(*) from user_matches um where um.concert_id = e.id)
from evenements e
left join salles s on s.id = e.salle_id
left join observations o on o.evenement_id = e.id
where e.maintenu_le is not null and e.date >= current_date
group by e.id, s.nom
order by e.date, e.artiste_norm;
"""


def charger() -> dict[str, dict[str, str]]:
    if not FICHIER.exists():
        return {}
    return json.loads(FICHIER.read_text(encoding="utf-8"))


def enregistrer(donnees: dict[str, dict[str, str]]) -> None:
    FICHIER.write_text(
        json.dumps(donnees, ensure_ascii=False, indent=2, sort_keys=True) + "\n",
        encoding="utf-8",
    )


def fiches_maintenues() -> list[dict[str, str]]:
    colonnes = [
        "id",
        "artiste",
        "date",
        "heure",
        "salle",
        "absences",
        "derniere_obs",
        "suivis",
    ]
    lignes = [
        c for c in lot.lignes_psql(lot.executer_sql(REQUETE)) if len(c) == len(colonnes)
    ]
    return [dict(zip(colonnes, ligne)) for ligne in lignes]


def a_relire(fiche: dict[str, str], suivi: dict[str, dict[str, str]]) -> str | None:
    """Motif de relecture, ou None si la fiche est hors périmètre ou récemment relue."""
    aveugle = not fiche["derniere_obs"] or date.fromisoformat(
        fiche["derniere_obs"]
    ) < date.today() - timedelta(days=JOURS_SANS_OBSERVATION)
    if int(fiche["absences"]) < SEUIL_ABSENCES and not aveugle:
        return None
    entree = suivi.get(fiche["id"])
    if not entree:
        return "jamais relue"
    limite = date.today() - timedelta(days=JOURS_AVANT_RELECTURE)
    if date.fromisoformat(entree["lue_le"]) < limite:
        return f"relue le {entree['lue_le']}"
    if entree["statut"] == "non_verifiable":
        return "non vérifiable à la dernière lecture"
    return None


def noter(args: argparse.Namespace, fiches: list[dict[str, str]]) -> None:
    candidates = [f for f in fiches if f["id"].startswith(args.noter)]
    if len(candidates) != 1:
        sys.exit(
            f"{len(candidates)} fiche(s) pour le préfixe {args.noter} : précisez-le"
        )
    fiche = candidates[0]
    suivi = charger()
    suivi[fiche["id"]] = {
        "artiste": fiche["artiste"],
        "date": fiche["date"],
        "salle": fiche["salle"],
        "statut": args.statut,
        "etat": args.etat,
        "source": args.source,
        "lue_le": args.lue_le or date.today().isoformat(),
    }
    enregistrer(suivi)
    print(
        f"noté : {fiche['artiste']} {fiche['date']} ({fiche['salle']}) = {args.statut}"
    )


def lister(fiches: list[dict[str, str]]) -> None:
    suivi = charger()
    # Une fiche passée ou purgée n'a plus à rester dans le fichier.
    presentes = {f["id"] for f in fiches}
    for ancien in [i for i in suivi if i not in presentes]:
        del suivi[ancien]
    enregistrer(suivi)
    a_lire = [(f, a_relire(f, suivi)) for f in fiches]
    a_lire = [(f, motif) for f, motif in a_lire if motif]
    print(
        f"{len(fiches)} fiches maintenues à venir, {len(a_lire)} à relire au site officiel"
    )
    for f, motif in a_lire:
        print(
            f"{f['id'][:8]} | {f['artiste']} | {f['date']} {f['heure']} | {f['salle']} | "
            f"{f['absences']} absences | dernière observation {f['derniere_obs'] or 'aucune'} | "
            f"{f['suivis']} suivi(s) | {motif}"
        )
    annulees = [e for e in suivi.values() if e["statut"] == "annulee"]
    if annulees:
        print(
            f"{len(annulees)} fiche(s) notée(s) annulée(s) au site, encore présente(s) :"
        )
        for e in annulees:
            print(f"  {e['artiste']} {e['date']} ({e['salle']}) : {e['etat']}")


def main() -> None:
    parseur = argparse.ArgumentParser(description=(__doc__ or "").splitlines()[0])
    parseur.add_argument("--noter", help="préfixe d'identifiant de la fiche relue")
    parseur.add_argument("--statut", choices=STATUTS)
    parseur.add_argument("--etat", default="")
    parseur.add_argument("--source", default="")
    parseur.add_argument("--lue-le", dest="lue_le", help="date de lecture AAAA-MM-JJ si autre qu'aujourd'hui")
    args = parseur.parse_args()
    fiches = fiches_maintenues()
    if args.noter:
        if not args.statut or not args.source:
            sys.exit("--noter exige --statut et --source")
        noter(args, fiches)
    else:
        lister(fiches)


if __name__ == "__main__":
    main()
