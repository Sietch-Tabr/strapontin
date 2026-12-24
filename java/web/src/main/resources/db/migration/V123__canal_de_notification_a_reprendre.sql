-- Un canal en échec alors que l'autre a livré reste dû : un seul horodatage ne le disait pas.
ALTER TABLE user_matches
    ADD COLUMN canal_a_reprendre text
        CONSTRAINT ck_user_matches_canal_a_reprendre CHECK (canal_a_reprendre IN ('EMAIL', 'PUSH'));

CREATE INDEX idx_user_matches_canal_a_reprendre ON user_matches (user_id)
    WHERE canal_a_reprendre IS NOT NULL;
