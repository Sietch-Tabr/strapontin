-- Salle qui regroupe plusieurs scènes jouant des spectacles différents au même créneau : posé par
-- un administrateur, il évite de signaler ou de fusionner ces créneaux comme des doublons.
ALTER TABLE salles ADD COLUMN plusieurs_scenes boolean NOT NULL DEFAULT false;
