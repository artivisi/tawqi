-- An API client with holder_admin may use the holder part of the admin API (appointments, ending
-- holdings, identifier corrections, reading positions and holders). It is an application credential:
-- no person owns it and it has no expiry; it stops working when revoked or replaced.
ALTER TABLE api_clients ADD COLUMN holder_admin BOOLEAN NOT NULL DEFAULT FALSE;
