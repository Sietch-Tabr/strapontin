-- Seule une vente observée après la première annulation remet une fiche en vente.
ALTER TABLE evenements ADD COLUMN annule_le timestamptz;

UPDATE evenements SET annule_le = now() WHERE statut = 'cancelled';
