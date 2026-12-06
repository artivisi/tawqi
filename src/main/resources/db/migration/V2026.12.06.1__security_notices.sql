-- Detection notices (docs/legal-and-usage.md, "Signer identification"): ACTIVATED goes to the
-- official and tawqi.mail.security-notice-recipients on every authenticator enrollment or
-- position activation; SIGNED goes to the official on every personal signature.
ALTER TABLE mail_outbox DROP CONSTRAINT chk_mail_kind;
ALTER TABLE mail_outbox ADD CONSTRAINT chk_mail_kind
    CHECK (kind IN ('ACTIVATION_INVITE', 'SIGNATURE_REQUESTED', 'ACTIVATED', 'SIGNED'));
