-- SHA-256 of the current signed PDF, so an uploaded PDF on the public verify page can be
-- matched to the document issued here.
ALTER TABLE documents
    ADD COLUMN signed_sha256 VARCHAR(64),
    ADD CONSTRAINT chk_document_signed_sha256 CHECK ((signed_storage_path IS NULL) = (signed_sha256 IS NULL));

CREATE INDEX idx_documents_signed_sha256 ON documents (signed_sha256);
