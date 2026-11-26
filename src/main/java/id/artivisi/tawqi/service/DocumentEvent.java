package id.artivisi.tawqi.service;

import id.artivisi.tawqi.domain.DocumentStatus;
import java.time.Instant;
import java.util.UUID;

/** Published inside the transaction that changes a document's status; webhooks dispatch after commit. */
public record DocumentEvent(UUID documentId, DocumentStatus status, Instant occurredAt, String reason) {
}
