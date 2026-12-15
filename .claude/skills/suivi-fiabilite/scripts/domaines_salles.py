"""Pages de programmation officielles des salles déjà lues avec succès par le suivi.

Une entrée par salle (fragment du nom normalisé). À compléter à chaque lecture réussie d'un
site officiel : ne jamais y inscrire un domaine deviné, seulement un domaine réellement lu.
"""

import re
import unicodedata

PROGRAMMATION_OFFICIELLE: dict[str, str] = {
    "le triton": "https://letriton.com/",
    "melo damelie": "https://lemelodamelie.com/pieces-a-l-affiche",
    "galabru": "https://theatregalabru.com/",
    "gaite montparnasse": "https://www.gaite-montparnasse.com/",
}


def normaliser(texte: str) -> str:
    sans_accent = unicodedata.normalize("NFKD", texte or "").encode("ascii", "ignore").decode()
    return re.sub(r"[^a-z0-9]+", " ", sans_accent.lower()).strip()


def page_officielle(nom_salle: str) -> str | None:
    """Page de programmation connue de la salle, ou None si aucun domaine n'a encore été lu."""
    nom = normaliser(nom_salle)
    for fragment, url in PROGRAMMATION_OFFICIELLE.items():
        if fragment in nom:
            return url
    return None
