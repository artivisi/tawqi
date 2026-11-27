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

@Entity
@Table(name = "webhook_deliveries")
public class WebhookDelivery extends BaseAuditableEntity {

    public enum Status { PENDING, DELIVERED, FAILED }

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "document_id", nullable = false, updatable = false)
    private Document document;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "api_client_id", nullable = false, updatable = false)
    private ApiClient apiClient;

    @Enumerated(EnumType.STRING)
    @Column(name = "event", nullable = false, updatable = false)
    private DocumentStatus event;

    @Column(name = "url", nullable = false, updatable = false)
    private String url;

    /** Exact bytes (UTF-8) that are sent and signed; kept so retries send an identical body. */
    @Column(name = "payload", nullable = false, updatable = false)
    private String payload;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "last_attempt_at")
    private Instant lastAttemptAt;

    @Column(name = "last_error")
    private String lastError;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    protected WebhookDelivery() {
    }

    public WebhookDelivery(Document document, ApiClient apiClient, DocumentStatus event, String url, String payload) {
        this.document = document;
        this.apiClient = apiClient;
        this.event = event;
        this.url = url;
        this.payload = payload;
        this.status = Status.PENDING;
        this.attempts = 0;
        setCreatedBy("system");
        setUpdatedBy("system");
    }

    public void recordFailure(String error, Instant at, boolean finalAttempt) {
        attempts++;
        lastAttemptAt = at;
        lastError = error;
        if (finalAttempt) {
            status = Status.FAILED;
        }
    }

    /** Admin retry of a FAILED delivery: sent again with the same body, attempts counted afresh. */
    public void requeue(String actor) {
        if (status != Status.FAILED) {
            throw new IllegalStateException("Webhook delivery " + getId() + " is " + status + ", not FAILED");
        }
        status = Status.PENDING;
        attempts = 0;
        setUpdatedBy(actor);
    }

    public void recordSuccess(Instant at) {
        attempts++;
        lastAttemptAt = at;
        deliveredAt = at;
        status = Status.DELIVERED;
    }

    public Document getDocument() {
        return document;
    }

    public ApiClient getApiClient() {
        return apiClient;
    }

    public DocumentStatus getEvent() {
        return event;
    }

    public String getUrl() {
        return url;
    }

    public String getPayload() {
        return payload;
    }

    public Status getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public Instant getLastAttemptAt() {
        return lastAttemptAt;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getDeliveredAt() {
        return deliveredAt;
    }
}
