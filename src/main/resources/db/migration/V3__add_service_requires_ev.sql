ALTER TABLE services ADD COLUMN requires_ev BOOLEAN NOT NULL DEFAULT FALSE;
UPDATE services SET requires_ev = TRUE WHERE id = 3;
