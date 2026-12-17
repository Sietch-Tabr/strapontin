-- V118__identifiant_salle_placeminute.sql
--
-- Le Kilowatt était lu comme un site à part (identifiant de salle « kilowatt ») ; Placeminute est
-- désormais une source unique dont chaque salle porte « placeminute:<nom normalisé> ». Le lien de la
-- salle est renommé pour que ses fiches et leurs adresses soient retrouvées, sans doublon ni nouvelle
-- salle. Rien n'est renommé si l'identifiant cible existe déjà (le worker a lu Placeminute avant la
-- migration et créé une seconde salle) : l'ancien lien reste alors, et les deux salles se fusionnent à la main.

UPDATE salle_sources
SET identifiant_externe = 'placeminute:le kilowatt'
WHERE source = 'site_salle'
  AND identifiant_externe = 'kilowatt'
  AND NOT EXISTS (
    SELECT 1 FROM salle_sources autre
    WHERE autre.source = 'site_salle' AND autre.identifiant_externe = 'placeminute:le kilowatt');
