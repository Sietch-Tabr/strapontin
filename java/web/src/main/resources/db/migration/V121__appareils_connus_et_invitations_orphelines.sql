-- Les appareils d'une session disparaissent avec elle : la détection d'un nouvel appareil a
-- besoin d'un historique qui survit à la déconnexion.
CREATE TABLE appareils_connus (
    user_id        text        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    user_agent     text        NOT NULL,
    mode_affichage text        NOT NULL,
    vu_le          timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, user_agent, mode_affichage)
);

INSERT INTO appareils_connus (user_id, user_agent, mode_affichage, vu_le)
SELECT user_id, left(COALESCE(user_agent, ''), 512), COALESCE(mode_affichage, 'INCONNU'), max(cree_le)
FROM session_appareils
GROUP BY 1, 2, 3;

-- Invitations activées dont le compte a été supprimé : leur adresse n'a plus à être conservée.
DELETE FROM invitations_utilisateurs i
WHERE i.active_le IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM users u WHERE lower(u.email) = lower(i.email));
