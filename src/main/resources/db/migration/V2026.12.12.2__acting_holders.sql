-- Acting holder (Plh, Pelaksana Harian): stands in for the definitive holder during an absence, so
-- its term overlaps the definitive holder's. Terms may not overlap within the same kind. The
-- certificate title and the visible signature read "Plh. <position title>".
ALTER TABLE position_holders ADD COLUMN acting BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE position_holders DROP CONSTRAINT ex_position_holder_term;
ALTER TABLE position_holders ADD CONSTRAINT ex_position_holder_term EXCLUDE USING gist (
    signer_id WITH =, acting WITH =, daterange(term_start, term_end, '[]') WITH &&) WHERE (ended_at IS NULL);
