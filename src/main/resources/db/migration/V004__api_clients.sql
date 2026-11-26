-- Client applications and their API keys (docs/developer-guide/README.md, "Authentication";
-- docs/manual/01-admin.md §3.2).

CREATE TABLE api_clients (
    id UUID PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    -- First characters of the key, for identification in the admin UI and logs.
    key_prefix VARCHAR(16) NOT NULL,
    -- SHA-256 (hex) of the full key. The key itself is shown once and never stored.
    key_hash VARCHAR(64) NOT NULL,
    -- HMAC secret for webhooks, encrypted with Vault Transit (tawqi.vault.webhook-secret-key).
    webhook_secret_ciphertext TEXT NOT NULL,
    revoked_at TIMESTAMPTZ,
    revoked_by VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    CONSTRAINT uq_api_clients_name UNIQUE (name),
    CONSTRAINT uq_api_clients_key_hash UNIQUE (key_hash),
    CONSTRAINT chk_api_clients_name CHECK (name ~ '^[a-z0-9][a-z0-9-]*$'),
    CONSTRAINT chk_api_clients_revoked CHECK ((revoked_at IS NULL) = (revoked_by IS NULL))
);

-- Document types the client may submit.
CREATE TABLE api_client_document_types (
    api_client_id UUID NOT NULL REFERENCES api_clients(id),
    document_type_code VARCHAR(64) NOT NULL REFERENCES document_types(code),
    PRIMARY KEY (api_client_id, document_type_code)
);

-- Signers the client may address: personal signers for POST /documents,
-- institutional signers for POST /documents/sign-now.
CREATE TABLE api_client_signers (
    api_client_id UUID NOT NULL REFERENCES api_clients(id),
    signer_id UUID NOT NULL REFERENCES signers(id),
    PRIMARY KEY (api_client_id, signer_id)
);

ALTER TABLE documents ADD COLUMN api_client_id UUID REFERENCES api_clients(id);
CREATE INDEX idx_documents_api_client_id ON documents (api_client_id);
