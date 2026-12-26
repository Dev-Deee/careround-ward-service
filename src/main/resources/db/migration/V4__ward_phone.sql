-- The phone at the ward's desk, for an administrator who has to call a ward that does not answer. Optional.
ALTER TABLE wards ADD COLUMN IF NOT EXISTS phone character varying(40);
