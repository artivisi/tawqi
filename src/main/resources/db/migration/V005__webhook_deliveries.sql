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
