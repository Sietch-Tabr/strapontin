-- Un événement Resend est réservé avant son traitement (deux livraisons simultanées ne le traitent
-- plus deux fois) : « en_cours » pendant le traitement, « termine » une fois abouti,
-- « echec_alerte » quand seule l'alerte a échoué (la trace est déjà écrite, le rejeu ne la répète pas).
-- Les lignes existantes ont toutes été enregistrées après un traitement abouti.
ALTER TABLE webhooks_resend_recus
    ADD COLUMN etat text NOT NULL DEFAULT 'termine'
        CHECK (etat IN ('en_cours', 'termine', 'echec_alerte'));
