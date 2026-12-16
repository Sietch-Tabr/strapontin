-- V116__cles_normalisees_ligatures.sql
--
-- Les ligatures « œ » et « æ » donnaient une espace dans les clés normalisées (« b uf a l usine ») ;
-- elles sont désormais développées en « oe » et « ae ». Les clés déjà stockées sont recalculées
-- depuis le nom brut, uniquement quand la clé actuelle est bien celle de l'ancienne règle : une
-- clé d'une autre origine n'est pas touchée. Une clé qui entrerait en collision avec une fiche
-- existante est laissée telle quelle (le contrôle d'intégrité la signale). Aucune salle du
-- référentiel ne contient de ligature à la date de la migration.

CREATE FUNCTION pg_temp.cle_texte(texte text, oe text, ae text) RETURNS text
LANGUAGE sql IMMUTABLE AS $$
    SELECT btrim(regexp_replace(
        regexp_replace(
            replace(unaccent(replace(replace(lower(texte), 'œ', oe), 'æ', ae)), '$', ''),
            '[ ‘’`\-–—]&[ ‘’`\-–—]', ' and ', 'g'),
        '[^a-z0-9]+', ' ', 'g'))
$$;

-- Fiches : une clé par fiche, la plus récente des observations qui portent la ligature.
CREATE TEMP TABLE reprise_evenements ON COMMIT DROP AS
SELECT DISTINCT ON (e.id) e.id, e.date, e.heure, e.salle_id,
       pg_temp.cle_texte(o.artiste_brut, 'oe', 'ae') AS cle
FROM evenements e
JOIN observations o ON o.evenement_id = e.id
WHERE o.artiste_brut ~ '[œæŒÆ]'
  AND e.artiste_norm = pg_temp.cle_texte(o.artiste_brut, ' ', ' ')
ORDER BY e.id, o.updated_at DESC;

UPDATE evenements e
SET artiste_norm = r.cle
FROM (
    SELECT r.*,
           row_number() OVER (PARTITION BY r.cle, r.date, r.heure, r.salle_id ORDER BY r.id) AS rang
    FROM reprise_evenements r
) r
WHERE e.id = r.id
  AND r.rang = 1
  AND e.artiste_norm <> r.cle
  AND NOT EXISTS (
      SELECT 1 FROM evenements autre
      WHERE autre.artiste_norm = r.cle AND autre.date = r.date
        AND autre.heure IS NOT DISTINCT FROM r.heure
        AND autre.salle_id IS NOT DISTINCT FROM r.salle_id);

-- Autres artistes d'une soirée.
UPDATE evenement_artistes ea
SET artiste_norm = r.cle
FROM (
    SELECT ea2.evenement_id, ea2.artiste_norm AS ancienne,
           pg_temp.cle_texte(ea2.artiste_nom, 'oe', 'ae') AS cle,
           row_number() OVER (
               PARTITION BY ea2.evenement_id, pg_temp.cle_texte(ea2.artiste_nom, 'oe', 'ae')
               ORDER BY ea2.artiste_norm) AS rang
    FROM evenement_artistes ea2
    WHERE ea2.artiste_nom ~ '[œæŒÆ]'
      AND ea2.artiste_norm = pg_temp.cle_texte(ea2.artiste_nom, ' ', ' ')
) r
WHERE ea.evenement_id = r.evenement_id
  AND ea.artiste_norm = r.ancienne
  AND r.rang = 1
  AND r.ancienne <> r.cle
  AND NOT EXISTS (
      SELECT 1 FROM evenement_artistes autre
      WHERE autre.evenement_id = r.evenement_id AND autre.artiste_norm = r.cle);

-- Référentiel d'artistes.
UPDATE artistes a
SET nom_norm = r.cle
FROM (
    SELECT a2.id, pg_temp.cle_texte(a2.nom, 'oe', 'ae') AS cle,
           row_number() OVER (PARTITION BY pg_temp.cle_texte(a2.nom, 'oe', 'ae') ORDER BY a2.id) AS rang
    FROM artistes a2
    WHERE a2.nom ~ '[œæŒÆ]'
      AND a2.nom_norm = pg_temp.cle_texte(a2.nom, ' ', ' ')
) r
WHERE a.id = r.id
  AND r.rang = 1
  AND a.nom_norm <> r.cle
  AND NOT EXISTS (SELECT 1 FROM artistes autre WHERE autre.nom_norm = r.cle);

DROP FUNCTION pg_temp.cle_texte(text, text, text);
