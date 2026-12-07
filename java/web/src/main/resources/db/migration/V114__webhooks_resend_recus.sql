-- Événements Resend déjà traités, par identifiant Svix : un événement rejoué dans la fenêtre de
-- tolérance de la signature n'est pas traité deux fois. Les lignes de plus de 7 jours sont purgées
-- à la réception (le volume est de quelques événements par jour).
CREATE TABLE webhooks_resend_recus (
    svix_id text PRIMARY KEY,
    recu_le timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX webhooks_resend_recus_recu_le_idx ON webhooks_resend_recus (recu_le);
