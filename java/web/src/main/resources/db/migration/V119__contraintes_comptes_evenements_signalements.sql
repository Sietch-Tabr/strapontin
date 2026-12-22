-- Sans salle connue, deux villes sont deux événements.
ALTER TABLE evenements DROP CONSTRAINT uq_evenements;
CREATE UNIQUE INDEX uq_evenements ON evenements
    (artiste_norm, date, heure, salle_id, (CASE WHEN salle_id IS NULL THEN lower(ville) END))
    NULLS NOT DISTINCT;

ALTER TABLE accounts ADD CONSTRAINT uq_accounts_utilisateur_fournisseur UNIQUE (user_id, provider_id);

ALTER TABLE signalements_matching
    ADD CONSTRAINT ck_signalements_confiance CHECK (confiance IN ('basse', 'moyenne', 'haute')),
    ADD CONSTRAINT ck_signalements_entite CHECK (entite_type IN
        ('artiste', 'departement', 'evenement', 'invariant', 'salle', 'utilisateur'));

-- Préfixes déjà couverts par uq_observations et uq_evenements.
DROP INDEX idx_observations_evenement_id;
DROP INDEX idx_evenements_artiste_norm;
