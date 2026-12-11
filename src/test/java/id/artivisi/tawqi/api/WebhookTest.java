package id.artivisi.tawqi.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import id.artivisi.tawqi.TawqiTestConfig;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.domain.WebhookDelivery;
import id.artivisi.tawqi.domain.WorkflowType;
import id.artivisi.tawqi.repository.WebhookDeliveryRepository;
import id.artivisi.tawqi.service.ApiClientService;
import id.artivisi.tawqi.service.Commands;
import id.artivisi.tawqi.service.SigningService;
import id.artivisi.tawqi.service.WebhookService;
import id.artivisi.tawqi.support.Fixtures;
import id.artivisi.tawqi.support.WebhookReceiver;
import id.artivisi.tawqi.support.WebhookReceiver.Received;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;

/** Webhook delivery to an HTTPS receiver: HMAC, events, retries, failure record. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TawqiTestConfig.class)
@ActiveProfiles("test")
class WebhookTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private Fixtures fixtures;
    @Autowired
    private ApiClientService apiClientService;
    @Autowired
    private SigningService signingService;
    @Autowired
    private WebhookDeliveryRepository deliveryRepository;

    private String letterType;
    private Signer kaprodi;
    private ApiClientService.IssuedCredentials client;

    @BeforeEach
    void setUp() {
        letterType = fixtures.documentType("SURAT_PENGANTAR_MAGANG", "Surat Pengantar Magang");
        kaprodi = fixtures.activePersonalSigner("Dr. Ahmad Fauzi", "Ketua Program Studi SI", Set.of(letterType));
        client = apiClientService.create("siakad-" + UUID.randomUUID().toString().substring(0, 8),
                Set.of(letterType), Set.of(kaprodi.getUsername()), "test");
    }

    @Test
    void signedAndRevokedEventsAreSignedWithClientSecret() {
        String path = "/cb/" + UUID.randomUUID();
        UUID id = submit(WebhookReceiver.url(path, 0));

        signingService.sign(id, kaprodi.getUsername(), SigningService.READ_STATEMENT, "10.0.0.2");
        await().atMost(Duration.ofSeconds(10)).until(() -> WebhookReceiver.received(path).size() == 1);
        signingService.revoke(id, "Diterbitkan ulang", client.client().getName(), "10.0.0.1");
        await().atMost(Duration.ofSeconds(10)).until(() -> WebhookReceiver.received(path).size() == 2);

        List<Received> calls = WebhookReceiver.received(path);
        for (Received r : calls) {
            assertThat(r.header(WebhookService.HEADER_SIGNATURE))
                    .isEqualTo("sha256=" + WebhookService.hmacSha256(client.webhookSecret(), r.body()));
            assertThat(r.header("Content-Type")).isEqualTo("application/json");
            assertThat(r.header(WebhookService.HEADER_DELIVERY)).isNotBlank();
        }
        @SuppressWarnings("unchecked") Map<String, Object> signed = JSON.readValue(calls.get(0).body(), Map.class);
        assertThat(signed.get("status")).isEqualTo("SIGNED");
        assertThat(signed.get("documentId")).isEqualTo(id.toString());
        assertThat(signed).containsKeys("externalReference", "documentCode", "timestamp")
                .doesNotContainKeys("reason", "rejectionKind");
        Map<?, ?> revoked = JSON.readValue(calls.get(1).body(), Map.class);
        assertThat(revoked.get("status")).isEqualTo("REVOKED");
        assertThat(revoked.get("reason")).isEqualTo("Diterbitkan ulang");
    }

    @Test
    void rejectionCarriesReason() {
        String path = "/cb/" + UUID.randomUUID();
        UUID id = submit(WebhookReceiver.url(path, 0));

        signingService.reject(id, kaprodi.getUsername(), "Tanggal salah", "10.0.0.2");

        await().atMost(Duration.ofSeconds(10)).until(() -> WebhookReceiver.received(path).size() == 1);
        Map<?, ?> body = JSON.readValue(WebhookReceiver.received(path).getFirst().body(), Map.class);
        assertThat(body.get("status")).isEqualTo("REJECTED");
        assertThat(body.get("reason")).isEqualTo("Tanggal salah");
        assertThat(body.get("rejectionKind")).isEqualTo("SIGNER_REJECTED");
    }

    @Test
    void retriesUntilDeliveredWithIdenticalBody() {
        String path = "/cb/" + UUID.randomUUID();
        UUID id = submit(WebhookReceiver.url(path, 2));

        signingService.sign(id, kaprodi.getUsername(), SigningService.READ_STATEMENT, "10.0.0.2");

        await().atMost(Duration.ofSeconds(20)).until(() -> delivery(id).getStatus() == WebhookDelivery.Status.DELIVERED);
        List<Received> calls = WebhookReceiver.received(path);
        assertThat(calls).hasSize(3);
        assertThat(calls.stream().map(r -> new String(r.body())).distinct().toList()).hasSize(1);
        assertThat(calls.stream().map(r -> r.header(WebhookService.HEADER_DELIVERY)).distinct().toList()).hasSize(1);
        assertThat(delivery(id).getAttempts()).isEqualTo(3);
    }

    @Test
    void marksFailedAfterRetriesAreExhausted() {
        String path = "/cb/" + UUID.randomUUID();
        UUID id = submit(WebhookReceiver.url(path, 100));

        signingService.sign(id, kaprodi.getUsername(), SigningService.READ_STATEMENT, "10.0.0.2");

        await().atMost(Duration.ofSeconds(30)).until(() -> delivery(id).getStatus() == WebhookDelivery.Status.FAILED);
        assertThat(WebhookReceiver.received(path)).hasSize(4);
        assertThat(delivery(id).getAttempts()).isEqualTo(4);
        assertThat(delivery(id).getLastError()).isEqualTo("HTTP 500");
    }

    private WebhookDelivery delivery(UUID documentId) {
        return deliveryRepository.findByDocumentIdOrderByCreatedAtAsc(documentId).getFirst();
    }

    private UUID submit(String callbackUrl) {
        var cmd = new Commands.Submit("siakad:surat:" + UUID.randomUUID(), letterType, "Surat",
                new Commands.Subject("Aisyah", "2021110001", "NIM"), LocalDate.of(2026, 11, 26),
                List.of(new Commands.SignerAssignment(kaprodi.getUsername(), Fixtures.BOX_RIGHT, null)),
                WorkflowType.SINGLE, callbackUrl, "surat.pdf", Fixtures.pdf(1));
        return signingService.submit(cmd, client.client(), client.client().getName(), "10.0.0.1").document().getId();
    }
}
