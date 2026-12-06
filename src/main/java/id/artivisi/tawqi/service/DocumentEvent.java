package id.artivisi.tawqi.service;

import id.artivisi.tawqi.domain.DocumentStatus;
import id.artivisi.tawqi.domain.RejectionKind;
import java.time.Instant;
import java.util.UUID;

/**
 * Published inside the transaction that changes a document's status; webhooks dispatch after
 * commit. {@code rejectionKind} is set exactly when the status is REJECTED.
 */
public record DocumentEvent(UUID documentId, DocumentStatus status, Instant occurredAt, String reason,
                            RejectionKind rejectionKind) {

    public DocumentEvent {
        if ((status == DocumentStatus.REJECTED) != (rejectionKind != null)) {
            throw new IllegalArgumentException("rejectionKind is required for REJECTED and only for it: "
                    + status + "/" + rejectionKind);
        }
    }
}
