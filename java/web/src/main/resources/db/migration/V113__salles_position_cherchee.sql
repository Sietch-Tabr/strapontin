-- Dernier essai de géocodage d'une salle sans position : l'essai suivant attend un mois, un lieu
-- que Nominatim ne connaît pas n'est pas réinterrogé chaque nuit.
ALTER TABLE salles ADD COLUMN position_cherchee_le timestamptz;
