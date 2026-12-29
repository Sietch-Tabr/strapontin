-- Valeurs décidées par l'administrateur : ni la collecte ni les contrôles nocturnes ne les remplacent.
-- L'horodatage vaut verrou ; une écriture qui ne le change pas laisse la valeur en place.
ALTER TABLE salles
    ADD COLUMN position_admin_le  timestamptz,
    ADD COLUMN ville_admin_le     timestamptz,
    ADD COLUMN dept_admin_le      timestamptz,
    ADD COLUMN wikidata_ecartes   text[] NOT NULL DEFAULT '{}',
    DROP CONSTRAINT salles_origine_position_check,
    ADD CONSTRAINT salles_origine_position_check
        CHECK (origine_position IN ('wikidata', 'sources', 'geocodage', 'administrateur'));

CREATE FUNCTION conserver_decisions_salle() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    -- Élément Wikidata écarté : l'enrichissement qui le retrouve n'écrit rien de cet élément.
    IF NEW.wikidata_id = ANY (NEW.wikidata_ecartes)
       AND NEW.wikidata_id IS DISTINCT FROM OLD.wikidata_id THEN
        RETURN NULL;
    END IF;
    IF OLD.position_admin_le IS NOT NULL
       AND NEW.position_admin_le IS NOT DISTINCT FROM OLD.position_admin_le THEN
        NEW.latitude := OLD.latitude;
        NEW.longitude := OLD.longitude;
        NEW.origine_position := OLD.origine_position;
    END IF;
    IF OLD.ville_admin_le IS NOT NULL
       AND NEW.ville_admin_le IS NOT DISTINCT FROM OLD.ville_admin_le THEN
        NEW.ville := OLD.ville;
    END IF;
    IF OLD.dept_admin_le IS NOT NULL
       AND NEW.dept_admin_le IS NOT DISTINCT FROM OLD.dept_admin_le THEN
        NEW.dept := OLD.dept;
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER conserver_decisions BEFORE UPDATE ON salles
    FOR EACH ROW EXECUTE FUNCTION conserver_decisions_salle();

-- 'annulee' : séance annulée, montrée comme telle. 'ecartee' : fiche en trop ou erronée, masquée ;
-- la ligne reste, sans quoi la billetterie qui la publie encore la recréerait.
ALTER TABLE evenements
    ADD COLUMN decision_admin    text CHECK (decision_admin IN ('annulee', 'ecartee')),
    ADD COLUMN decision_admin_le timestamptz,
    ADD CONSTRAINT ck_evenements_decision CHECK ((decision_admin IS NULL) = (decision_admin_le IS NULL));

CREATE FUNCTION conserver_decision_evenement() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.decision_admin_le IS NOT DISTINCT FROM OLD.decision_admin_le THEN
        NEW.statut := 'cancelled';
        NEW.annule_le := OLD.annule_le;
        NEW.suppression_suggeree_le := NULL;
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER conserver_decision BEFORE UPDATE ON evenements
    FOR EACH ROW WHEN (OLD.decision_admin IS NOT NULL)
    EXECUTE FUNCTION conserver_decision_evenement();

-- Commune et département décidés sur la salle : affichés sur ses fiches, quoi que publie la billetterie.
CREATE FUNCTION appliquer_lieu_decide() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    lieu record;
BEGIN
    SELECT ville, dept, ville_admin_le, dept_admin_le INTO lieu FROM salles WHERE id = NEW.salle_id;
    IF lieu.ville_admin_le IS NOT NULL THEN
        NEW.ville := lieu.ville;
    END IF;
    IF lieu.dept_admin_le IS NOT NULL THEN
        NEW.dept := lieu.dept;
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER lieu_decide BEFORE INSERT OR UPDATE ON evenements
    FOR EACH ROW WHEN (NEW.salle_id IS NOT NULL)
    EXECUTE FUNCTION appliquer_lieu_decide();

-- Une anomalie corrigée, écartée avec son motif ou refermée seule ; `avant` permet d'annuler la décision.
ALTER TABLE signalements_matching
    ADD COLUMN resolution text CHECK (resolution IN ('corrigee', 'ecartee')),
    ADD COLUMN motif      text,
    ADD COLUMN avant      jsonb;

UPDATE signalements_matching SET resolution = 'ecartee', motif = 'Marquée comme traitée'
WHERE resolu_manuellement;

CREATE INDEX idx_signalements_resolus ON signalements_matching (resolu_le DESC)
    WHERE resolution IS NOT NULL;

CREATE OR REPLACE VIEW concerts AS
SELECT
    ev.id, meilleure.artiste_brut AS artiste, ev.artiste_norm, ev.date, ev.heure,
    meilleure.salle_brut AS salle, ev.salle_norm, ev.ville, ev.dept, meilleure.url,
    meilleure.source, COALESCE(majoritaire.classification, ev.classification) AS classification,
    ev.genre, ev.statut, ev.disponible,
    ev.first_seen, ev.updated_at, ev.presale_debut, ev.presale_nom, ev.salle_cle,
    ev.salle_id, ev.artiste_id, ev.absences_consecutives, ev.absence_detectee_le,
    ev.suppression_suggeree_le, ev.date_a_confirmer
FROM evenements ev
LEFT JOIN LATERAL (
    SELECT o.artiste_brut, o.salle_brut, o.url, o.source
    FROM observations o
    WHERE o.evenement_id = ev.id
    ORDER BY (CASE WHEN o.url ~* '/pack/' THEN 10 ELSE 0 END
              + CASE o.source::text
                  WHEN 'ticketmaster' THEN 1 WHEN 'eventim' THEN 2 WHEN 'digitick' THEN 3 ELSE 4 END),
             o.updated_at DESC, o.first_seen, o.id
    LIMIT 1
) meilleure ON true
LEFT JOIN LATERAL (
    SELECT x.classification
    FROM evenements x
    WHERE ev.artiste_id IS NOT NULL AND x.artiste_id = ev.artiste_id
      AND x.classification IS NOT NULL
    GROUP BY x.classification
    ORDER BY count(*) DESC, x.classification
    LIMIT 1
) majoritaire ON true
WHERE ev.decision_admin IS DISTINCT FROM 'ecartee';
