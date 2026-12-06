package id.artivisi.tawqi.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;

/** One outgoing email in {@code mail_outbox}; sent by {@code MailService}'s poller. */
@Entity
@Table(name = "mail_outbox")
public class MailMessage extends BaseAuditableEntity {

    public enum Kind { ACTIVATION_INVITE, SIGNATURE_REQUESTED, ACTIVATED, SIGNED }

    public enum Status { PENDING, SENT, FAILED }

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, updatable = false)
    private Kind kind;

    @Column(name = "recipient", nullable = false, updatable = false)
    private String recipient;

    @Column(name = "subject", nullable = false, updatable = false)
    private String subject;

    @Column(name = "body", nullable = false, updatable = false)
    private String body;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "document_id", updatable = false)
    private Document document;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "last_attempt_at")
    private Instant lastAttemptAt;

    @Column(name = "last_error")
    private String lastError;

    @Column(name = "sent_at")
    private Instant sentAt;

    protected MailMessage() {
    }

    public MailMessage(Kind kind, String recipient, String subject, String body, Document document,
                       Instant now, String actor) {
        this.kind = kind;
        this.recipient = recipient;
        this.subject = subject;
        this.body = body;
        this.document = document;
        this.status = Status.PENDING;
        this.attempts = 0;
        this.nextAttemptAt = now;
        setCreatedBy(actor);
        setUpdatedBy(actor);
    }

    /** Admin retry of a FAILED message: due now, attempts counted afresh. */
    public void requeue(Instant now, String actor) {
        if (status != Status.FAILED) {
            throw new IllegalStateException("Mail " + getId() + " is " + status + ", not FAILED");
        }
        status = Status.PENDING;
        attempts = 0;
        nextAttemptAt = now;
        setUpdatedBy(actor);
    }

    public void recordSuccess(Instant at) {
        attempts++;
        lastAttemptAt = at;
        sentAt = at;
        status = Status.SENT;
        setUpdatedBy("system");
    }

    /** {@code retryAt} null: final attempt, the message becomes FAILED. */
    public void recordFailure(String error, Instant at, Instant retryAt) {
        attempts++;
        lastAttemptAt = at;
        lastError = error;
        if (retryAt == null) {
            status = Status.FAILED;
        } else {
            nextAttemptAt = retryAt;
        }
        setUpdatedBy("system");
    }

    public Kind getKind() {
        return kind;
    }

    public String getRecipient() {
        return recipient;
    }

    public String getSubject() {
        return subject;
    }

    public String getBody() {
        return body;
    }

    public Document getDocument() {
        return document;
    }

    public Status getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getSentAt() {
        return sentAt;
    }
}
