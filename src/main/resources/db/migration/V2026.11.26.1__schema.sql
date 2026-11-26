-- Tawqi schema.
-- Signer types: docs/signer-types.md. Verification fields: docs/legal-and-usage.md and
-- docs/developer-guide/README.md. Every value is set explicitly by the application;
-- columns have no defaults except where noted.

-- Document types: the unit of authorisation for API keys and signer allow-lists,
-- and the label shown on the public verify page.
CREATE TABLE document_types (
    code VARCHAR(64) PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    CONSTRAINT chk_document_type_code CHECK (code ~ '^[A-Z][A-Z0-9_]*$')
);

-- Signers --------------------------------------------------------------------

CREATE TABLE signers (
    id UUID PRIMARY KEY,
    username VARCHAR(255) NOT NULL UNIQUE,
    display_name VARCHAR(255) NOT NULL,
    email VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    deleted_at TIMESTAMPTZ,
    type VARCHAR(20) NOT NULL,
    position VARCHAR(255),
    appointment_sk_number VARCHAR(255),
    appointment_sk_date DATE,
    term_start DATE,
    term_end DATE,
    unit_name VARCHAR(255),
    authorising_sk_number VARCHAR(255),
    authorising_sk_date DATE,
    accountable_position VARCHAR(255),
    CONSTRAINT chk_signer_type CHECK (type IN ('PERSONAL', 'INSTITUTIONAL')),
    CONSTRAINT chk_signer_personal CHECK (type <> 'PERSONAL' OR (
        email IS NOT NULL
        AND position IS NOT NULL
        AND appointment_sk_number IS NOT NULL
        AND appointment_sk_date IS NOT NULL
        AND term_start IS NOT NULL
        AND term_end IS NOT NULL
        AND term_end > term_start
        AND unit_name IS NULL
        AND authorising_sk_number IS NULL
        AND authorising_sk_date IS NULL
        AND accountable_position IS NULL)),
    CONSTRAINT chk_signer_institutional CHECK (type <> 'INSTITUTIONAL' OR (
        unit_name IS NOT NULL
        AND authorising_sk_number IS NOT NULL
        AND authorising_sk_date IS NOT NULL
        AND accountable_position IS NOT NULL
        AND email IS NULL
        AND position IS NULL
        AND appointment_sk_number IS NULL
        AND appointment_sk_date IS NULL
        AND term_start IS NULL
        AND term_end IS NULL))
);

CREATE INDEX idx_signers_username ON signers (username);
CREATE INDEX idx_signers_deleted_at ON signers (deleted_at);

CREATE FUNCTION signers_type_immutable() RETURNS trigger AS $$
BEGIN
    IF NEW.type <> OLD.type THEN
        RAISE EXCEPTION 'signers.type is set at creation and cannot change (signer %)', OLD.id;
    END IF;
    RETURN NEW;
END
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_signers_type_immutable
    BEFORE UPDATE OF type ON signers
    FOR EACH ROW EXECUTE FUNCTION signers_type_immutable();

-- Document types a signer may sign: per position (personal) or per SK (institutional).
CREATE TABLE signer_document_types (
    signer_id UUID NOT NULL REFERENCES signers(id),
    document_type_code VARCHAR(64) NOT NULL REFERENCES document_types(code),
    PRIMARY KEY (signer_id, document_type_code)
);

-- Signer certificates: each links a signer to an OpenBao Transit key and the certificate
-- issued for that key's public key.
CREATE TABLE signer_certificates (
    id UUID PRIMARY KEY,
    signer_id UUID NOT NULL REFERENCES signers(id),
    transit_key_name VARCHAR(255) NOT NULL,
    certificate_serial VARCHAR(255),
    issued_at TIMESTAMPTZ,
    expires_at TIMESTAMPTZ,
    revoked_at TIMESTAMPTZ,
    active BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    certificate_pem TEXT,
    issuing_ca_pem TEXT
);

CREATE INDEX idx_signer_certificates_signer_id ON signer_certificates (signer_id);
CREATE INDEX idx_signer_certificates_active ON signer_certificates (active);
-- At most one active certificate per signer.
CREATE UNIQUE INDEX uq_signer_certificates_active ON signer_certificates (signer_id) WHERE active;

-- Client applications and their API keys (docs/developer-guide/README.md, "Authentication";
-- docs/manual/01-admin.md §3.2).
CREATE TABLE api_clients (
    id UUID PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    -- First characters of the key, for identification in the admin UI and logs.
    key_prefix VARCHAR(16) NOT NULL,
    -- SHA-256 (hex) of the full key. The key itself is shown once and never stored.
    key_hash VARCHAR(64) NOT NULL,
    -- HMAC secret for webhooks, encrypted with OpenBao Transit (tawqi.openbao.webhook-secret-key).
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

-- Templates and batches (bulk signing; not built yet) --------------------------

CREATE TABLE templates (
    id UUID PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    storage_path VARCHAR(1000) NOT NULL,
    field_mapping JSONB,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    deleted_at TIMESTAMPTZ
);

CREATE INDEX idx_templates_active ON templates (active);
CREATE INDEX idx_templates_deleted_at ON templates (deleted_at);

CREATE TABLE batches (
    id UUID PRIMARY KEY,
    template_id UUID REFERENCES templates(id),
    signer_id UUID NOT NULL REFERENCES signers(id),
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    total_count INT NOT NULL DEFAULT 0,
    completed_count INT NOT NULL DEFAULT 0,
    failed_count INT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    CONSTRAINT chk_batch_status CHECK (status IN ('PENDING', 'PROCESSING', 'COMPLETED', 'FAILED'))
);

CREATE INDEX idx_batches_status ON batches (status);
CREATE INDEX idx_batches_signer_id ON batches (signer_id);

-- Documents ------------------------------------------------------------------

CREATE TABLE documents (
    id UUID PRIMARY KEY,
    document_code VARCHAR(40) NOT NULL UNIQUE,
    title VARCHAR(500) NOT NULL,
    description TEXT,
    original_filename VARCHAR(255) NOT NULL,
    storage_path VARCHAR(1000) NOT NULL,
    signed_storage_path VARCHAR(1000),
    status VARCHAR(20) NOT NULL,
    submitted_by VARCHAR(255),
    batch_id UUID,
    created_at TIMESTAMPTZ NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    deleted_at TIMESTAMPTZ,
    verification_token VARCHAR(22) NOT NULL,
    document_type_code VARCHAR(64) NOT NULL REFERENCES document_types(code),
    external_reference VARCHAR(255) NOT NULL,
    submission_hash VARCHAR(64) NOT NULL,
    subject_name VARCHAR(255) NOT NULL,
    subject_identifier VARCHAR(255),
    subject_identifier_label VARCHAR(100),
    issue_date DATE NOT NULL,
    callback_url VARCHAR(1000),
    requested_by_user VARCHAR(255),
    requested_by_unit VARCHAR(255),
    signed_at TIMESTAMPTZ,
    revoked_at TIMESTAMPTZ,
    revocation_reason TEXT,
    revoked_by VARCHAR(255),
    api_client_id UUID REFERENCES api_clients(id),
    -- SHA-256 of the current signed PDF, so an uploaded PDF on the public verify page can
    -- be matched to the document issued here.
    signed_sha256 VARCHAR(64),
    CONSTRAINT fk_documents_batch_id FOREIGN KEY (batch_id) REFERENCES batches(id),
    CONSTRAINT chk_document_status CHECK (status IN ('DRAFT', 'PENDING', 'SIGNED', 'REJECTED', 'REVOKED')),
    CONSTRAINT uq_documents_verification_token UNIQUE (verification_token),
    CONSTRAINT uq_documents_external_reference UNIQUE (external_reference),
    CONSTRAINT chk_document_subject_identifier CHECK (
        (subject_identifier IS NULL) = (subject_identifier_label IS NULL)),
    CONSTRAINT chk_document_revocation CHECK (
        (status = 'REVOKED') = (revoked_at IS NOT NULL)
        AND (revoked_at IS NULL) = (revocation_reason IS NULL)
        AND (revoked_at IS NULL) = (revoked_by IS NULL)),
    CONSTRAINT chk_document_signed CHECK (
        status NOT IN ('SIGNED', 'REVOKED') OR (signed_at IS NOT NULL AND signed_storage_path IS NOT NULL)),
    CONSTRAINT chk_document_signed_sha256 CHECK ((signed_storage_path IS NULL) = (signed_sha256 IS NULL))
);

CREATE INDEX idx_documents_document_code ON documents (document_code);
CREATE INDEX idx_documents_status ON documents (status);
CREATE INDEX idx_documents_batch_id ON documents (batch_id);
CREATE INDEX idx_documents_deleted_at ON documents (deleted_at);
CREATE INDEX idx_documents_document_type ON documents (document_type_code);
CREATE INDEX idx_documents_api_client_id ON documents (api_client_id);
CREATE INDEX idx_documents_signed_sha256 ON documents (signed_sha256);

-- Signing workflows: how a document gets signed (one per document).
CREATE TABLE signing_workflows (
    id UUID PRIMARY KEY,
    document_id UUID NOT NULL REFERENCES documents(id),
    workflow_type VARCHAR(20) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    CONSTRAINT chk_workflow_type CHECK (workflow_type IN ('SINGLE', 'SEQUENTIAL')),
    CONSTRAINT uq_signing_workflows_document UNIQUE (document_id)
);

CREATE INDEX idx_signing_workflows_document_id ON signing_workflows (document_id);

-- Signing requests: one per signer, with that signer's visible signature box
-- (PDF points, bottom-left origin; page -1 = last page).
CREATE TABLE signing_requests (
    id UUID PRIMARY KEY,
    workflow_id UUID NOT NULL REFERENCES signing_workflows(id),
    signer_id UUID NOT NULL REFERENCES signers(id),
    sequence_order INT NOT NULL,
    status VARCHAR(20) NOT NULL,
    rejection_reason TEXT,
    signed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    placement_page INT NOT NULL,
    placement_x REAL NOT NULL,
    placement_y REAL NOT NULL,
    placement_width REAL NOT NULL,
    placement_height REAL NOT NULL,
    CONSTRAINT chk_signing_request_status CHECK (status IN ('PENDING', 'SIGNED', 'REJECTED')),
    CONSTRAINT chk_signing_request_placement CHECK (
        placement_page <> 0 AND placement_x >= 0 AND placement_y >= 0
        AND placement_width > 0 AND placement_height > 0),
    CONSTRAINT uq_signing_requests_order UNIQUE (workflow_id, sequence_order)
);

CREATE INDEX idx_signing_requests_workflow_id ON signing_requests (workflow_id);
CREATE INDEX idx_signing_requests_signer_id ON signing_requests (signer_id);
CREATE INDEX idx_signing_requests_status ON signing_requests (status);

-- Webhook deliveries (docs/developer-guide/README.md, "Webhooks"). Written in the same
-- transaction as the status change; dispatched after commit. FAILED rows are shown to the admin.
CREATE TABLE webhook_deliveries (
    id UUID PRIMARY KEY,
    document_id UUID NOT NULL REFERENCES documents(id),
    api_client_id UUID NOT NULL REFERENCES api_clients(id),
    event VARCHAR(20) NOT NULL,
    url VARCHAR(1000) NOT NULL,
    payload TEXT NOT NULL,
    status VARCHAR(20) NOT NULL,
    attempts INT NOT NULL,
    last_attempt_at TIMESTAMPTZ,
    last_error TEXT,
    delivered_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    CONSTRAINT chk_webhook_event CHECK (event IN ('SIGNED', 'REJECTED', 'REVOKED')),
    CONSTRAINT chk_webhook_status CHECK (status IN ('PENDING', 'DELIVERED', 'FAILED')),
    CONSTRAINT chk_webhook_delivered CHECK ((status = 'DELIVERED') = (delivered_at IS NOT NULL))
);

CREATE INDEX idx_webhook_deliveries_status ON webhook_deliveries (status);
CREATE INDEX idx_webhook_deliveries_document ON webhook_deliveries (document_id);

-- Audit entries: append-only log.
CREATE TABLE audit_entries (
    id UUID PRIMARY KEY,
    entity_type VARCHAR(50) NOT NULL,
    entity_id UUID NOT NULL,
    action VARCHAR(50) NOT NULL,
    actor VARCHAR(255) NOT NULL,
    details JSONB,
    ip_address VARCHAR(45),
    created_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_audit_entries_entity ON audit_entries (entity_type, entity_id);
CREATE INDEX idx_audit_entries_actor ON audit_entries (actor);
CREATE INDEX idx_audit_entries_created_at ON audit_entries (created_at);

-- Human-readable document codes (<prefix>-<year>-<number>).
CREATE SEQUENCE document_code_seq START WITH 1 INCREMENT BY 1;
