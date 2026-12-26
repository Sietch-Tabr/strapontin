"""Sites officiels des salles déjà lus avec succès par le suivi.

Les données vivent dans salles_officielles.json (dossier du skill), une entrée par salle. À
compléter à chaque lecture réussie d'un site officiel : ne jamais y inscrire un domaine
deviné, seulement un domaine réellement lu, avec la date de lecture.
"""

import json
import re
import unicodedata
from pathlib import Path

REGISTRE = Path(__file__).resolve().parent.parent / "salles_officielles.json"


def charger() -> list[dict[str, str]]:
    return json.loads(REGISTRE.read_text(encoding="utf-8"))["salles"]


def normaliser(texte: str) -> str:
    sans_accent = (
        unicodedata.normalize("NFKD", texte or "").encode("ascii", "ignore").decode()
    )
    return re.sub(r"[^a-z0-9]+", " ", sans_accent.lower()).strip()


def fiche_salle(nom_salle: str) -> dict[str, str] | None:
    """Entrée du registre dont le fragment figure, par mots entiers, dans le nom de la salle."""
    nom = normaliser(nom_salle)
    for entree in charger():
        # Mots entiers (« le k » n'est pas « Le Klub »), article élidé collé admis (« lAtelier »).
        if re.search(rf"\b[ld]?{re.escape(normaliser(entree['fragment']))}\b", nom):
            return entree
    return None


def page_officielle(nom_salle: str) -> str | None:
    """Page de programmation connue de la salle, ou None si aucun domaine n'a encore été lu."""
    entree = fiche_salle(nom_salle)
    return entree["page"] if entree else None
