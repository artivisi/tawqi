-- Signer portal (docs/signer-types.md, docs/manual/02-penanda-tangan.md).
-- A portal account is one person: Google login (OIDC subject), TOTP, and the in-person
-- identity check. Each personal signer (one position) belongs to one account; a person
-- with two positions has one account and two signers.

CREATE TABLE portal_accounts (
    id UUID PRIMARY KEY,
    -- Institutional address; matched against the OIDC email claim at first login.
    email VARCHAR(255) NOT NULL,
    -- OIDC "sub", bound at first login; later logins are matched by it.
    oidc_subject VARCHAR(255),
    -- In-person identity check (UU ITE Art. 11 e). Required before activation.
    identity_checked_at TIMESTAMPTZ,
    identity_checked_by VARCHAR(255),
    identity_documents VARCHAR(500),
    -- TOTP secret, encrypted with OpenBao Transit (tawqi.openbao.totp-secret-key).
    totp_secret_ciphertext TEXT,
    totp_enrolled_at TIMESTAMPTZ,
    -- Last accepted TOTP time step: a code is accepted once.
    totp_last_step BIGINT,
    totp_failed_attempts INT NOT NULL,
    totp_locked_until TIMESTAMPTZ,
    last_login_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(255) NOT NULL,
    CONSTRAINT uq_portal_accounts_email UNIQUE (email),
    CONSTRAINT uq_portal_accounts_oidc_subject UNIQUE (oidc_subject),
    CONSTRAINT chk_portal_account_email CHECK (email = lower(email) AND email LIKE '_%@_%'),
    CONSTRAINT chk_portal_account_identity CHECK (
        (identity_checked_at IS NULL) = (identity_checked_by IS NULL)
        AND (identity_checked_at IS NULL) = (identity_documents IS NULL)),
    CONSTRAINT chk_portal_account_totp CHECK (
        (totp_secret_ciphertext IS NULL) = (totp_enrolled_at IS NULL)
        AND (totp_enrolled_at IS NOT NULL OR totp_last_step IS NULL)
        AND totp_failed_attempts >= 0)
);

-- The email moves to the account; consent is recorded per position at its activation.
ALTER TABLE signers ADD COLUMN portal_account_id UUID REFERENCES portal_accounts(id);
ALTER TABLE signers ADD COLUMN consent_accepted_at TIMESTAMPTZ;
ALTER TABLE signers DROP CONSTRAINT chk_signer_personal;
ALTER TABLE signers DROP CONSTRAINT chk_signer_institutional;
ALTER TABLE signers DROP COLUMN email;
ALTER TABLE signers ADD CONSTRAINT chk_signer_personal CHECK (type <> 'PERSONAL' OR (
        portal_account_id IS NOT NULL
        AND position IS NOT NULL
        AND appointment_sk_number IS NOT NULL
        AND appointment_sk_date IS NOT NULL
        AND term_start IS NOT NULL
        AND term_end IS NOT NULL
        AND term_end > term_start
        AND unit_name IS NULL
        AND authorising_sk_number IS NULL
        AND authorising_sk_date IS NULL
        AND accountable_position IS NULL));
ALTER TABLE signers ADD CONSTRAINT chk_signer_institutional CHECK (type <> 'INSTITUTIONAL' OR (
        unit_name IS NOT NULL
        AND authorising_sk_number IS NOT NULL
        AND authorising_sk_date IS NOT NULL
        AND accountable_position IS NOT NULL
        AND portal_account_id IS NULL
        AND consent_accepted_at IS NULL
        AND position IS NULL
        AND appointment_sk_number IS NULL
        AND appointment_sk_date IS NULL
        AND term_start IS NULL
        AND term_end IS NULL));

CREATE INDEX idx_signers_portal_account_id ON signers (portal_account_id);

-- Outgoing email (activation invitations, documents waiting for a signer). Written in the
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
    CONSTRAINT chk_mail_kind CHECK (kind IN ('ACTIVATION_INVITE', 'SIGNATURE_REQUESTED')),
    CONSTRAINT chk_mail_status CHECK (status IN ('PENDING', 'SENT', 'FAILED')),
    CONSTRAINT chk_mail_sent CHECK ((status = 'SENT') = (sent_at IS NOT NULL))
);

CREATE INDEX idx_mail_outbox_due ON mail_outbox (status, next_attempt_at);
CREATE INDEX idx_mail_outbox_document ON mail_outbox (document_id);

-- Where the portal sends an official back after activation started from this client
-- (sign.<host>/aktivasi?client=<name>). Taken from here, never from the request.
ALTER TABLE api_clients ADD COLUMN portal_return_url VARCHAR(1000);
ALTER TABLE api_clients ADD CONSTRAINT chk_api_client_portal_return_url
    CHECK (portal_return_url IS NULL OR portal_return_url ~ '^https?://[^/?#]+/');
