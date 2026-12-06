-- Tawqi schema (consolidated 2026-12-06; installations created before it are reset).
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

-- Signers and positions --------------------------------------------------------

-- A signer is what applications address: a position (personal; its holders change) or an
-- institutional key (unattended signing). docs/signer-types.md.
CREATE TABLE signers (
    id UUID PRIMARY KEY,
    type VARCHAR(20) NOT NULL,
    -- Stable code applications send (signers[].username, institutionalKey); never reused.
    username VARCHAR(255) NOT NULL,
    -- Personal: position title, printed under the holder's name and in the certificate (T).
    position VARCHAR(255),
    -- Institutional: certificate CN, unit, and the SK that authorises unattended signing.
    display_name VARCHAR(255),
    unit_name VARCHAR(255),
    authorising_sk_number VARCHAR(255),
    authorising_sk_date DATE,
    accountable_position VARCHAR(255),
    -- Ended (position abolished, key withdrawn): no longer addressable. Holders are ended first.
    deleted_at TIMESTAMPTZ,
    end_reason TEXT,
    ended_by VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    CONSTRAINT uq_signers_username UNIQUE (username),
    CONSTRAINT chk_signer_username CHECK (username ~ '^[a-z0-9][a-z0-9.-]*$'),
    CONSTRAINT chk_signer_type CHECK (type IN ('PERSONAL', 'INSTITUTIONAL')),
    CONSTRAINT chk_signer_personal CHECK (type <> 'PERSONAL' OR (
        position IS NOT NULL
        AND display_name IS NULL
        AND unit_name IS NULL
        AND authorising_sk_number IS NULL
        AND authorising_sk_date IS NULL
        AND accountable_position IS NULL)),
    CONSTRAINT chk_signer_institutional CHECK (type <> 'INSTITUTIONAL' OR (
        display_name IS NOT NULL
        AND unit_name IS NOT NULL
        AND authorising_sk_number IS NOT NULL
        AND authorising_sk_date IS NOT NULL
        AND accountable_position IS NOT NULL
        AND position IS NULL)),
    CONSTRAINT chk_signer_ended
        CHECK ((deleted_at IS NULL) = (end_reason IS NULL) AND (deleted_at IS NULL) = (ended_by IS NULL))
);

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

-- Portal accounts: one person. Google login (OIDC subject) and TOTP.
CREATE TABLE portal_accounts (
    id UUID PRIMARY KEY,
    -- Institutional address; matched against the OIDC email claim at first login.
    email VARCHAR(255) NOT NULL,
    -- OIDC "sub", bound at first login; later logins are matched by it.
    oidc_subject VARCHAR(255),
    -- TOTP secret, encrypted with OpenBao Transit (tawqi.openbao.totp-secret-key).
    totp_secret_ciphertext TEXT,
    totp_enrolled_at TIMESTAMPTZ,
    -- Last accepted TOTP time step: a code is accepted once.
    totp_last_step BIGINT,
    totp_failed_attempts INT NOT NULL,
    totp_locked_until TIMESTAMPTZ,
    last_login_at TIMESTAMPTZ,
    -- Admin role (docs/manual/01-admin.md): the first admin by provisioning, later ones on the admin pages.
    admin_granted_at TIMESTAMPTZ,
    admin_granted_by VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    CONSTRAINT uq_portal_accounts_email UNIQUE (email),
    CONSTRAINT uq_portal_accounts_oidc_subject UNIQUE (oidc_subject),
    CONSTRAINT chk_portal_account_email CHECK (email = lower(email) AND email LIKE '_%@_%'),
    CONSTRAINT chk_portal_account_totp CHECK (
        (totp_secret_ciphertext IS NULL) = (totp_enrolled_at IS NULL)
        AND (totp_enrolled_at IS NOT NULL OR totp_last_step IS NULL)
        AND totp_failed_attempts >= 0),
    CONSTRAINT chk_portal_account_admin CHECK ((admin_granted_at IS NULL) = (admin_granted_by IS NULL))
);

-- Position holders: one person in one position under one appointment SK. The SK names the
-- person's institutional email (docs/legal-and-usage.md, requirement 5); its PDF is stored
-- and hashed. Holders of one position never overlap in term while not ended.
CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE TABLE position_holders (
    id UUID PRIMARY KEY,
    signer_id UUID NOT NULL REFERENCES signers(id),
    portal_account_id UUID NOT NULL REFERENCES portal_accounts(id),
    -- Certificate CN: the holder's name with titles, as written in the SK.
    display_name VARCHAR(255) NOT NULL,
    -- Nomor induk from the SK. NIP: the institution's employee number (internal; given only to
    -- admins and to applications granted the position). NIDN: lecturers only (public).
    nip VARCHAR(50) NOT NULL,
    nidn VARCHAR(10),
    appointment_sk_number VARCHAR(255) NOT NULL,
    appointment_sk_date DATE NOT NULL,
    appointment_sk_sha256 VARCHAR(64) NOT NULL,
    -- Relative to tawqi.storage.path.
    appointment_sk_path VARCHAR(1000) NOT NULL,
    term_start DATE NOT NULL,
    term_end DATE NOT NULL,
    -- Consent statement accepted at activation.
    consent_accepted_at TIMESTAMPTZ,
    -- Ended before or at the end of term (moved, replaced, misuse); the certificate is revoked.
    ended_at TIMESTAMPTZ,
    end_reason TEXT,
    ended_by VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    CONSTRAINT chk_position_holder_term CHECK (term_end > term_start),
    CONSTRAINT chk_position_holder_nidn CHECK (nidn ~ '^[0-9]{10}$'),
    CONSTRAINT chk_position_holder_sk_sha256 CHECK (appointment_sk_sha256 ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_position_holder_ended
        CHECK ((ended_at IS NULL) = (end_reason IS NULL) AND (ended_at IS NULL) = (ended_by IS NULL)),
    CONSTRAINT ex_position_holder_term EXCLUDE USING gist (
        signer_id WITH =, daterange(term_start, term_end, '[]') WITH &&) WHERE (ended_at IS NULL)
);

CREATE INDEX idx_position_holders_signer ON position_holders (signer_id);
CREATE INDEX idx_position_holders_account ON position_holders (portal_account_id);

-- Signer certificates: each links an OpenBao Transit key to the certificate issued for its
-- public key. Personal: one per holder (holder_id set), expiring at the holder's term end.
-- Institutional: holder_id null.
CREATE TABLE signer_certificates (
    id UUID PRIMARY KEY,
    signer_id UUID NOT NULL REFERENCES signers(id),
    holder_id UUID REFERENCES position_holders(id),
    transit_key_name VARCHAR(255) NOT NULL,
    certificate_serial VARCHAR(255) NOT NULL,
    certificate_pem TEXT NOT NULL,
    issuing_ca_pem TEXT NOT NULL,
    issued_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    active BOOLEAN NOT NULL,
    revoked_at TIMESTAMPTZ,
    revocation_reason TEXT,
    created_at TIMESTAMPTZ NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    CONSTRAINT chk_signer_certificate_revoked
        CHECK ((revoked_at IS NULL) = (revocation_reason IS NULL) AND (revoked_at IS NULL OR NOT active))
);

CREATE INDEX idx_signer_certificates_signer_id ON signer_certificates (signer_id);
-- At most one active certificate per holder, and per institutional key.
CREATE UNIQUE INDEX uq_signer_certificates_active_holder ON signer_certificates (holder_id)
    WHERE active AND holder_id IS NOT NULL;
CREATE UNIQUE INDEX uq_signer_certificates_active_key ON signer_certificates (signer_id)
    WHERE active AND holder_id IS NULL;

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
    -- Where the portal sends an official back after activation started from this client
    -- (sign.<host>/aktivasi?client=<name>). Taken from here, never from the request.
    portal_return_url VARCHAR(1000),
    revoked_at TIMESTAMPTZ,
    revoked_by VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    CONSTRAINT uq_api_clients_name UNIQUE (name),
    CONSTRAINT uq_api_clients_key_hash UNIQUE (key_hash),
    CONSTRAINT chk_api_clients_name CHECK (name ~ '^[a-z0-9][a-z0-9-]*$'),
    CONSTRAINT chk_api_clients_revoked CHECK ((revoked_at IS NULL) = (revoked_by IS NULL)),
    CONSTRAINT chk_api_client_portal_return_url
        CHECK (portal_return_url IS NULL OR portal_return_url ~ '^https?://[^/?#]+/')
);

-- Document types the client may submit.
CREATE TABLE api_client_document_types (
    api_client_id UUID NOT NULL REFERENCES api_clients(id),
    document_type_code VARCHAR(64) NOT NULL REFERENCES document_types(code),
    PRIMARY KEY (api_client_id, document_type_code)
);

-- Signers the client may address: positions for POST /documents, institutional keys for
-- POST /documents/sign-now.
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
-- (PDF points, bottom-left origin; page -1 = last page). A position's request is bound at
-- submission to the holder in term that day; only that holder signs it. Institutional: null.
CREATE TABLE signing_requests (
    id UUID PRIMARY KEY,
    workflow_id UUID NOT NULL REFERENCES signing_workflows(id),
    signer_id UUID NOT NULL REFERENCES signers(id),
    holder_id UUID REFERENCES position_holders(id),
    sequence_order INT NOT NULL,
    status VARCHAR(20) NOT NULL,
    rejection_reason TEXT,
    -- SIGNER_REJECTED: the signer's decision. HOLDER_ENDED, TERM_ENDED: the holder left before
    -- signing; the application resubmits and the position routes to its next holder.
    rejection_kind VARCHAR(20),
    signed_at TIMESTAMPTZ,
    -- Name and title as signed (certificate CN and T); the verify page shows these after a
    -- holder or position is renamed.
    signer_name VARCHAR(255),
    signer_title TEXT,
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
    CONSTRAINT chk_signing_request_rejection CHECK (
        (status = 'REJECTED') = (rejection_kind IS NOT NULL AND rejection_reason IS NOT NULL)),
    CONSTRAINT chk_signing_request_signed CHECK (
        (status = 'SIGNED') = (signed_at IS NOT NULL AND signer_name IS NOT NULL AND signer_title IS NOT NULL)),
    CONSTRAINT chk_signing_request_rejection_kind CHECK (
        rejection_kind IN ('SIGNER_REJECTED', 'HOLDER_ENDED', 'TERM_ENDED')),
    CONSTRAINT chk_signing_request_placement CHECK (
        placement_page <> 0 AND placement_x >= 0 AND placement_y >= 0
        AND placement_width > 0 AND placement_height > 0),
    CONSTRAINT uq_signing_requests_order UNIQUE (workflow_id, sequence_order)
);

CREATE INDEX idx_signing_requests_workflow_id ON signing_requests (workflow_id);
CREATE INDEX idx_signing_requests_signer_id ON signing_requests (signer_id);
CREATE INDEX idx_signing_requests_holder_id ON signing_requests (holder_id);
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

-- Outgoing email: activation invitations, documents waiting for a signer, and detection
-- notices (ACTIVATED to the holder and tawqi.mail.security-notice-recipients; SIGNED to the holder). Written in the
-- transaction that causes it; sent by a poller with retries. FAILED rows stay for the admin.
CREATE TABLE mail_outbox (
    id UUID PRIMARY KEY,
    kind VARCHAR(40) NOT NULL,
    recipient VARCHAR(255) NOT NULL,
    subject VARCHAR(500) NOT NULL,
    body TEXT NOT NULL,
    document_id UUID REFERENCES documents(id),
    status VARCHAR(20) NOT NULL,
    attempts INT NOT NULL,
    next_attempt_at TIMESTAMPTZ NOT NULL,
    last_attempt_at TIMESTAMPTZ,
    last_error TEXT,
    sent_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    CONSTRAINT chk_mail_kind CHECK (kind IN ('ACTIVATION_INVITE', 'SIGNATURE_REQUESTED', 'ACTIVATED', 'SIGNED')),
    CONSTRAINT chk_mail_status CHECK (status IN ('PENDING', 'SENT', 'FAILED')),
    CONSTRAINT chk_mail_sent CHECK ((status = 'SENT') = (sent_at IS NOT NULL))
);

CREATE INDEX idx_mail_outbox_due ON mail_outbox (status, next_attempt_at);
CREATE INDEX idx_mail_outbox_document ON mail_outbox (document_id);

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
