-- Admin pages (docs/manual/01-admin.md).

-- An admin is a portal account with the admin role: Google login like an official, with or
-- without a position. The first admin is granted by provisioning; later ones on the admin pages.
ALTER TABLE portal_accounts ADD COLUMN admin_granted_at TIMESTAMPTZ;
ALTER TABLE portal_accounts ADD COLUMN admin_granted_by VARCHAR(255);
ALTER TABLE portal_accounts ADD CONSTRAINT chk_portal_account_admin
    CHECK ((admin_granted_at IS NULL) = (admin_granted_by IS NULL));

-- Ending a signer (end of term, moved position, suspected misuse): deleted_at is when it
-- ended; the reason and the admin who ended it are kept with it. The certificate is revoked.
ALTER TABLE signers ADD COLUMN end_reason TEXT;
ALTER TABLE signers ADD COLUMN ended_by VARCHAR(255);
ALTER TABLE signers ADD CONSTRAINT chk_signer_ended
    CHECK ((deleted_at IS NULL) = (end_reason IS NULL) AND (deleted_at IS NULL) = (ended_by IS NULL));

ALTER TABLE signer_certificates ADD COLUMN revocation_reason TEXT;
ALTER TABLE signer_certificates ADD CONSTRAINT chk_signer_certificate_revoked
    CHECK ((revoked_at IS NULL) = (revocation_reason IS NULL) AND (revoked_at IS NULL OR NOT active));

-- The signer username is the value applications send (signers[].username, institutionalKey).
ALTER TABLE signers ADD CONSTRAINT chk_signer_username CHECK (username ~ '^[a-z0-9][a-z0-9.-]*$');
