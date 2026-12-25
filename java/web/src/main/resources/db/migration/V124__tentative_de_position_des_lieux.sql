-- Les lieux que la source publie sans position restaient en tête de file et bloquaient les suivants.
ALTER TABLE salle_sources ADD COLUMN position_cherchee_le timestamptz;
