package id.artivisi.tawqi.service;

import id.artivisi.tawqi.config.TawqiProperties;
import id.artivisi.tawqi.domain.Document;
import id.artivisi.tawqi.domain.WebhookDelivery;
import id.artivisi.tawqi.repository.DocumentRepository;
import id.artivisi.tawqi.repository.WebhookDeliveryRepository;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.core.task.VirtualThreadTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Webhooks on SIGNED, REJECTED, REVOKED (docs/developer-guide/README.md, "Webhooks").
 * The delivery row is written in the transaction that changes the document; the HTTP call
 * runs after commit on a virtual thread. PENDING rows left by a restart are sent at startup.
 */
@Service
public class WebhookService {

    public static final String HEADER_SIGNATURE = "X-Tawqi-Signature";
    public static final String HEADER_DELIVERY = "X-Tawqi-Delivery";
    public static final String HEADER_EVENT = "X-Tawqi-Event";

    private static final Logger log = LoggerFactory.getLogger(WebhookService.class);

    private final WebhookDeliveryRepository deliveryRepository;
    private final DocumentRepository documentRepository;
    private final ApiClientService apiClientService;
    private final AuditService auditService;
    private final TransactionTemplate tx;
    private final JsonMapper jsonMapper;
    private final HttpClient httpClient;
    private final AsyncTaskExecutor executor = new VirtualThreadTaskExecutor("webhook-");
    private final Duration timeout;
    private final int retryCount;
    private final Duration retryDelay;

    public WebhookService(WebhookDeliveryRepository deliveryRepository, DocumentRepository documentRepository,
                          ApiClientService apiClientService, TransactionTemplate tx, JsonMapper jsonMapper,
                          AuditService auditService, TawqiProperties properties) {
        this.auditService = auditService;
        this.deliveryRepository = deliveryRepository;
        this.documentRepository = documentRepository;
        this.apiClientService = apiClientService;
        this.tx = tx;
        this.jsonMapper = jsonMapper;
        this.timeout = Duration.ofSeconds(properties.webhook().timeoutSeconds());
        this.retryCount = properties.webhook().retryCount();
        this.retryDelay = Duration.ofSeconds(properties.webhook().retryDelaySeconds());
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /** Runs inside the publishing transaction. Documents without an application callback get no webhook. */
    @EventListener
    public void onDocumentEvent(DocumentEvent event) {
        Document doc = documentRepository.findById(event.documentId())
                .orElseThrow(() -> new IllegalStateException("Document vanished: " + event.documentId()));
        if (doc.getApiClient() == null || doc.getCallbackUrl() == null) {
            return;
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("documentId", doc.getId());
        body.put("externalReference", doc.getExternalReference());
        body.put("documentCode", doc.getDocumentCode());
        body.put("status", event.status().name());
        body.put("timestamp", event.occurredAt().toString());
        if (event.reason() != null) {
            body.put("reason", event.reason());
        }
        if (event.rejectionKind() != null) {
            body.put("rejectionKind", event.rejectionKind().name());
        }
        WebhookDelivery delivery = deliveryRepository.save(new WebhookDelivery(doc, doc.getApiClient(),
                event.status(), doc.getCallbackUrl(), jsonMapper.writeValueAsString(body)));
        UUID id = delivery.getId();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                dispatchAsync(id);
            }
        });
    }

    /** Admin retry of a FAILED delivery; dispatched after commit. */
    @Transactional
    public void retry(UUID deliveryId, String actor, String ipAddress) {
        WebhookDelivery d = deliveryRepository.findById(deliveryId)
                .orElseThrow(() -> new Exceptions.NotFoundException("Webhook delivery not found: " + deliveryId));
        if (d.getStatus() != WebhookDelivery.Status.FAILED) {
            throw new Exceptions.ConflictException("Webhook delivery " + deliveryId + " is " + d.getStatus());
        }
        d.requeue(actor);
        auditService.log("WebhookDelivery", deliveryId, "RETRY_REQUESTED", actor,
                Map.of("document", d.getDocument().getDocumentCode(), "url", d.getUrl()), ipAddress);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                dispatchAsync(deliveryId);
            }
        });
    }

    @EventListener(ApplicationReadyEvent.class)
    public void resumePending() {
        var pending = deliveryRepository.findByStatusOrderByCreatedAtAsc(WebhookDelivery.Status.PENDING);
        if (!pending.isEmpty()) {
            log.info("Resuming {} pending webhook deliveries", pending.size());
        }
        pending.forEach(d -> dispatchAsync(d.getId()));
    }

    void dispatchAsync(UUID deliveryId) {
        executor.execute(() -> deliver(deliveryId));
    }

    private record Attempt(String url, String payload, String secret, String event, int attemptsSoFar) {
    }

    private void deliver(UUID deliveryId) {
        while (true) {
            Attempt a = tx.execute(s -> {
                WebhookDelivery d = deliveryRepository.findById(deliveryId)
                        .orElseThrow(() -> new IllegalStateException("Webhook delivery vanished: " + deliveryId));
                if (d.getStatus() != WebhookDelivery.Status.PENDING) {
                    return null;
                }
                return new Attempt(d.getUrl(), d.getPayload(), apiClientService.webhookSecret(d.getApiClient()),
                        d.getEvent().name(), d.getAttempts());
            });
            if (a == null) {
                return;
            }
            String error = send(deliveryId, a);
            boolean finalAttempt = a.attemptsSoFar() >= retryCount;
            tx.executeWithoutResult(s -> {
                WebhookDelivery d = deliveryRepository.findById(deliveryId).orElseThrow();
                Instant now = Instant.now();
                if (error == null) {
                    d.recordSuccess(now);
                } else {
                    d.recordFailure(error, now, finalAttempt);
                }
            });
            if (error == null) {
                log.info("Webhook {} {} delivered to {}", deliveryId, a.event(), a.url());
                return;
            }
            if (finalAttempt) {
                log.error("Webhook {} {} to {} FAILED after {} attempts: {}", deliveryId, a.event(), a.url(),
                        a.attemptsSoFar() + 1, error);
                return;
            }
            log.warn("Webhook {} {} to {} attempt {} failed: {}", deliveryId, a.event(), a.url(),
                    a.attemptsSoFar() + 1, error);
            try {
                Thread.sleep(retryDelay.multipliedBy(a.attemptsSoFar() + 1));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                log.error("Webhook {} interrupted; left PENDING, resent at next startup", deliveryId);
                return;
            }
        }
    }

    /** Returns null on a 2xx response, otherwise the error. */
    private String send(UUID deliveryId, Attempt a) {
        byte[] body = a.payload().getBytes(StandardCharsets.UTF_8);
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(a.url()))
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .header(HEADER_SIGNATURE, "sha256=" + hmacSha256(a.secret(), body))
                    .header(HEADER_DELIVERY, deliveryId.toString())
                    .header(HEADER_EVENT, a.event())
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                    .build();
            HttpResponse<Void> response = httpClient.send(request, HttpResponse.BodyHandlers.discarding());
            int status = response.statusCode();
            return status >= 200 && status < 300 ? null : "HTTP " + status;
        } catch (IOException | IllegalArgumentException e) {
            return e.getClass().getSimpleName() + ": " + e.getMessage();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "interrupted";
        }
    }

    public static String hmacSha256(String secret, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(body));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
        }
    }
}
