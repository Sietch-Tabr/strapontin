-- Distingue un match réellement annoncé à l'utilisateur d'un match marqué lu en silence
-- (séance indisponible dès sa création) : seul le premier appelle un message d'annulation.
ALTER TABLE user_matches ADD COLUMN annonce_envoyee boolean NOT NULL DEFAULT false;

-- Un match marqué lu en silence a vu_le égal à notification_envoyee_le (même instruction).
UPDATE user_matches
SET annonce_envoyee = true
WHERE notification_envoyee_le IS NOT NULL
  AND vu_le IS DISTINCT FROM notification_envoyee_le;
