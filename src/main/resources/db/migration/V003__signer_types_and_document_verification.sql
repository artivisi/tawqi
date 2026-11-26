-- Signer types (docs/signer-types.md) and document verification fields
-- (docs/legal-and-usage.md, product requirements 1-4; docs/developer-guide/README.md).
-- No column defaults: every value is set explicitly by the application.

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

-- Signers -------------------------------------------------------------------

ALTER TABLE signers
    ADD COLUMN type VARCHAR(20) NOT NULL,
    ADD COLUMN position VARCHAR(255),
    ADD COLUMN appointment_sk_number VARCHAR(255),
    ADD COLUMN appointment_sk_date DATE,
    ADD COLUMN term_start DATE,
    ADD COLUMN term_end DATE,
    ADD COLUMN unit_name VARCHAR(255),
    ADD COLUMN authorising_sk_number VARCHAR(255),
    ADD COLUMN authorising_sk_date DATE,
    ADD COLUMN accountable_position VARCHAR(255),
    ALTER COLUMN email DROP NOT NULL,
    ADD CONSTRAINT chk_signer_type CHECK (type IN ('PERSONAL', 'INSTITUTIONAL')),
    ADD CONSTRAINT chk_signer_personal CHECK (type <> 'PERSONAL' OR (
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
    ADD CONSTRAINT chk_signer_institutional CHECK (type <> 'INSTITUTIONAL' OR (
        unit_name IS NOT NULL
        AND authorising_sk_number IS NOT NULL
        AND authorising_sk_date IS NOT NULL
        AND accountable_position IS NOT NULL
        AND email IS NULL
        AND position IS NULL
        AND appointment_sk_number IS NULL
        AND appointment_sk_date IS NULL
        AND term_start IS NULL
        AND term_end IS NULL));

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

-- At most one active certificate per signer.
CREATE UNIQUE INDEX uq_signer_certificates_active ON signer_certificates (signer_id) WHERE active;

-- Documents -----------------------------------------------------------------

ALTER TABLE documents
    ALTER COLUMN document_code TYPE VARCHAR(40),
    ALTER COLUMN status DROP DEFAULT,
    ADD COLUMN verification_token VARCHAR(22) NOT NULL,
    ADD COLUMN document_type_code VARCHAR(64) NOT NULL REFERENCES document_types(code),
    ADD COLUMN external_reference VARCHAR(255) NOT NULL,
    ADD COLUMN submission_hash VARCHAR(64) NOT NULL,
    ADD COLUMN subject_name VARCHAR(255) NOT NULL,
    ADD COLUMN subject_identifier VARCHAR(255),
    ADD COLUMN subject_identifier_label VARCHAR(100),
    ADD COLUMN issue_date DATE NOT NULL,
    ADD COLUMN callback_url VARCHAR(1000),
    ADD COLUMN requested_by_user VARCHAR(255),
    ADD COLUMN requested_by_unit VARCHAR(255),
    ADD COLUMN signed_at TIMESTAMPTZ,
    ADD COLUMN revoked_at TIMESTAMPTZ,
    ADD COLUMN revocation_reason TEXT,
    ADD COLUMN revoked_by VARCHAR(255),
    DROP CONSTRAINT chk_document_status,
    ADD CONSTRAINT chk_document_status CHECK (status IN ('DRAFT', 'PENDING', 'SIGNED', 'REJECTED', 'REVOKED')),
    ADD CONSTRAINT uq_documents_verification_token UNIQUE (verification_token),
    ADD CONSTRAINT uq_documents_external_reference UNIQUE (external_reference),
    ADD CONSTRAINT chk_document_subject_identifier CHECK (
        (subject_identifier IS NULL) = (subject_identifier_label IS NULL)),
    ADD CONSTRAINT chk_document_revocation CHECK (
        (status = 'REVOKED') = (revoked_at IS NOT NULL)
        AND (revoked_at IS NULL) = (revocation_reason IS NULL)
        AND (revoked_at IS NULL) = (revoked_by IS NULL)),
    ADD CONSTRAINT chk_document_signed CHECK (
        status NOT IN ('SIGNED', 'REVOKED') OR (signed_at IS NOT NULL AND signed_storage_path IS NOT NULL));

CREATE INDEX idx_documents_document_type ON documents (document_type_code);

-- Signing requests: each signer's visible signature box (PDF points, bottom-left origin;
-- page -1 = last page).
ALTER TABLE signing_requests
    ALTER COLUMN sequence_order DROP DEFAULT,
    ALTER COLUMN status DROP DEFAULT,
    ADD COLUMN placement_page INT NOT NULL,
    ADD COLUMN placement_x REAL NOT NULL,
    ADD COLUMN placement_y REAL NOT NULL,
    ADD COLUMN placement_width REAL NOT NULL,
    ADD COLUMN placement_height REAL NOT NULL,
    ADD CONSTRAINT chk_signing_request_placement CHECK (
        placement_page <> 0 AND placement_x >= 0 AND placement_y >= 0
        AND placement_width > 0 AND placement_height > 0),
    ADD CONSTRAINT uq_signing_requests_order UNIQUE (workflow_id, sequence_order);

ALTER TABLE signing_workflows ADD CONSTRAINT uq_signing_workflows_document UNIQUE (document_id);
