-- V117__retirer_fiches_hors_de_france.sql
--
-- Les fiches à venir des salles sans département (lieux hors de France, ex. Luxembourg) restaient
-- en base : la billetterie les republiait à chaque cycle, ce qui retardait indéfiniment leur
-- purge. La source ne les publie plus ; celles déjà en base sont retirées ici, sauf si un
-- utilisateur suit l'artiste, la salle ou la fiche (mêmes garde-fous que la purge hors périmètre).
-- Les salles vidées partent à la purge nocturne des salles.
DELETE FROM evenements e
USING salles s
WHERE s.id = e.salle_id
  AND (s.dept IS NULL OR s.dept = '')
  AND e.dept IS NULL
  AND e.date >= CURRENT_DATE
  AND NOT EXISTS (SELECT 1 FROM user_artistes ua WHERE ua.artiste_id = e.artiste_id)
  AND NOT EXISTS (SELECT 1 FROM user_salles us WHERE us.salle_id = e.salle_id)
  AND NOT EXISTS (SELECT 1 FROM evenement_artistes ea
                  JOIN user_artistes ua ON ua.artiste_id = ea.artiste_id
                  WHERE ea.evenement_id = e.id)
  AND NOT EXISTS (SELECT 1 FROM user_matches um WHERE um.concert_id = e.id);
