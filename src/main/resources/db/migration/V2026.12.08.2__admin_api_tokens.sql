-- Personal admin API tokens (issue #4): an admin issues one on the admin pages for a tool acting
-- on their behalf (positions and appointments through /api/v1/admin/). Shown once; only the hash
-- is stored. A token works while unexpired, unrevoked, and while its owner holds the admin role.
CREATE TABLE admin_api_tokens (
    id UUID PRIMARY KEY,
    portal_account_id UUID NOT NULL REFERENCES portal_accounts(id),
    label VARCHAR(100) NOT NULL,
    -- First characters of the token, for identification in the admin UI and logs.
    token_prefix VARCHAR(16) NOT NULL,
    -- SHA-256 (hex) of the full token.
    token_hash VARCHAR(64) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    last_used_at TIMESTAMPTZ,
    revoked_at TIMESTAMPTZ,
    revoked_by VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    CONSTRAINT uq_admin_api_tokens_hash UNIQUE (token_hash)
);
CREATE INDEX idx_admin_api_tokens_account ON admin_api_tokens (portal_account_id);
