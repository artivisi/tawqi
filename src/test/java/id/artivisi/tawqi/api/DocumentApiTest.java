package id.artivisi.tawqi.api;

import static org.assertj.core.api.Assertions.assertThat;

import id.artivisi.tawqi.TawqiTestConfig;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.service.ApiClientService;
import id.artivisi.tawqi.service.PositionService;
import id.artivisi.tawqi.service.SigningService;
import id.artivisi.tawqi.service.VerificationService;
import id.artivisi.tawqi.support.Fixtures;
import id.artivisi.tawqi.support.Http;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;

/** REST contract of docs/developer-guide/README.md, through the embedded server. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TawqiTestConfig.class)
@ActiveProfiles("test")
class DocumentApiTest {

    private static final Map<String, Object> BOX = Map.of("page", -1, "x", 380, "y", 90, "width", 180, "height", 70);

    @LocalServerPort
    private int port;
    @Autowired
    private Fixtures fixtures;
    @Autowired
    private ApiClientService apiClientService;
    @Autowired
    private SigningService signingService;
    @Autowired
    private VerificationService verificationService;
    @Autowired
    private PositionService positionService;

    private RestClient sign;
    private String letterType;
    private String memoType;
    private Signer kaprodi;
    private Signer outsider;
    private Signer kiosk;
    private String silincahKey;
    private String silincahName;
    private String kioskKey;

    @BeforeEach
    void setUp() {
        sign = Http.client(port, "sign.test.local");
        letterType = fixtures.documentType("SURAT_PENGANTAR_MAGANG", "Surat Pengantar Magang");
        memoType = fixtures.documentType("MEMO", "Memo Akademik");
        kaprodi = fixtures.activePersonalSigner("Dr. Ahmad Fauzi", "Ketua Program Studi SI", Set.of(letterType, memoType));
        outsider = fixtures.activePersonalSigner("Dr. Lain", "Ketua Program Studi MI", Set.of(letterType));
        kiosk = fixtures.activeInstitutionalSigner("Layanan Akademik Mandiri", "Bagian Akademik", Set.of(letterType));
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        silincahName = "silincah-" + suffix;
        silincahKey = apiClientService.create(silincahName, Set.of(letterType),
                Set.of(kaprodi.getUsername()), "test").apiKey();
        kioskKey = apiClientService.create("kiosk-" + suffix, Set.of(letterType),
                Set.of(kiosk.getUsername()), "test").apiKey();
    }

    // ------------------------------------------------------------------ pattern A

    @Test
    void submitPollDownloadRoundTrip() {
        ResponseEntity<Map> created = submit(silincahKey, submitMetadata());
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        Map<?, ?> body = created.getBody();
        assertThat(body.get("status")).isEqualTo("PENDING");
        assertThat((String) body.get("verificationUrl")).isEqualTo("https://verify.test.local/d/" + body.get("verificationToken"));
        assertThat(created.getHeaders().getLocation()).hasToString("/api/v1/documents/" + body.get("id"));
        UUID id = UUID.fromString((String) body.get("id"));

        assertThat(get(silincahKey, "/api/v1/documents/" + id + "/signed.pdf", byte[].class).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        signingService.sign(id, kaprodi.getUsername(), "10.0.0.2");

        ResponseEntity<Map> polled = get(silincahKey, "/api/v1/documents/" + id, Map.class);
        assertThat(polled.getBody().get("status")).isEqualTo("SIGNED");
        assertThat((List<Map<String, Object>>) polled.getBody().get("signers")).singleElement()
                .satisfies(s -> {
                    assertThat(s.get("username")).isEqualTo(kaprodi.getUsername());
                    assertThat(s.get("status")).isEqualTo("SIGNED");
                    assertThat(s.get("role")).isEqualTo("Ketua Program Studi SI");
                    assertThat(s.get("name")).isEqualTo("Dr. Ahmad Fauzi");
                    assertThat(s.get("nip")).isEqualTo("1990010120260101");
                    assertThat(s.get("nidn")).isEqualTo("0101019001");
                    assertThat(s.get("rejectionKind")).isNull();
                });

        ResponseEntity<byte[]> pdf = get(silincahKey, "/api/v1/documents/" + id + "/signed.pdf", byte[].class);
        assertThat(pdf.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(pdf.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PDF);
        assertThat(verificationService.verifyPdf(pdf.getBody()).valid()).isTrue();
    }

    // ------------------------------------------------------------------ positions

    /** The holder in term today, as the application prints it beside the signature. */
    @Test
    void positionReturnsHolderInTerm() {
        ResponseEntity<Map> response = get(silincahKey, "/api/v1/positions/" + kaprodi.getUsername(), Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("code", kaprodi.getUsername())
                .containsEntry("title", "Ketua Program Studi SI");
        assertThat((Map<String, Object>) response.getBody().get("holder"))
                .containsEntry("name", "Dr. Ahmad Fauzi")
                .containsEntry("email", kaprodi.getUsername() + "@test.local")
                .containsEntry("nip", "1990010120260101")
                .containsEntry("nidn", "0101019001")
                .containsEntry("activated", true)
                .containsKeys("termStart", "termEnd");
    }

    /** Not granted to the client, or an institutional key: 404, as if it did not exist. */
    @Test
    void positionNotGrantedIsNotFound() {
        assertThat(get(silincahKey, "/api/v1/positions/" + outsider.getUsername(), Map.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(get(kioskKey, "/api/v1/positions/" + kiosk.getUsername(), Map.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void positionWithoutHolderInTermIsConflict() {
        String code = "waket3-" + UUID.randomUUID().toString().substring(0, 8);
        positionService.createPosition(new PositionService.NewPosition(code, "Wakil Ketua III", Set.of(letterType),
                Set.of(silincahName)), "test", null);
        ResponseEntity<Map> response = get(silincahKey, "/api/v1/positions/" + code, Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat((String) response.getBody().get("detail")).contains("has no holder in term on");
    }

    /** Every position granted to the client; a position with no holder in term today has a null holder. */
    @Test
    void positionsListsGrantedPositionsOnly() {
        String code = "waket3-" + UUID.randomUUID().toString().substring(0, 8);
        positionService.createPosition(new PositionService.NewPosition(code, "Wakil Ketua III", Set.of(letterType),
                Set.of(silincahName)), "test", null);
        ResponseEntity<List> response = get(silincahKey, "/api/v1/positions", List.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<Map<String, Object>> positions = response.getBody();
        assertThat(positions).extracting(p -> p.get("code"))
                .containsExactlyInAnyOrder(kaprodi.getUsername(), code);
        assertThat(positions).filteredOn(p -> p.get("code").equals(code)).singleElement()
                .satisfies(p -> assertThat(p.get("holder")).isNull());
        assertThat(positions).filteredOn(p -> p.get("code").equals(kaprodi.getUsername())).singleElement()
                .satisfies(p -> assertThat((Map<String, Object>) p.get("holder"))
                        .containsEntry("email", kaprodi.getUsername() + "@test.local"));
        assertThat(get(kioskKey, "/api/v1/positions", List.class).getBody()).isEmpty();
    }

    @Test
    void resubmissionReturnsExistingAndChangedContentConflicts() {
        Map<String, Object> metadata = submitMetadata();
        byte[] pdf = Fixtures.pdf(1);
        ResponseEntity<Map> first = submit(silincahKey, metadata, pdf);
        ResponseEntity<Map> again = submit(silincahKey, metadata, pdf);
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(again.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(again.getBody().get("id")).isEqualTo(first.getBody().get("id"));

        metadata.put("title", "Changed");
        ResponseEntity<Map> changed = submit(silincahKey, metadata, pdf);
        assertThat(changed.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(changed.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void missingFieldIsNamed() {
        Map<String, Object> metadata = submitMetadata();
        metadata.remove("issueDate");
        ResponseEntity<Map> response = submit(silincahKey, metadata);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().get("field")).isEqualTo("issueDate");
    }

    @Test
    void signerWithoutPlacementIsRejected() {
        Map<String, Object> metadata = submitMetadata();
        metadata.put("signers", List.of(Map.of("username", kaprodi.getUsername())));
        ResponseEntity<Map> response = submit(silincahKey, metadata);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().get("field")).isEqualTo("signers[0].signaturePlacement");
    }

    @Test
    void unknownFieldIsRejected() {
        Map<String, Object> metadata = submitMetadata();
        metadata.put("signaturePlacement", BOX);
        assertThat(submit(silincahKey, metadata).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void callbackMustBeHttps() {
        Map<String, Object> metadata = submitMetadata();
        metadata.put("callbackUrl", "http://silincah.test.local/cb");
        ResponseEntity<Map> response = submit(silincahKey, metadata);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().get("field")).isEqualTo("callbackUrl");
    }

    @Test
    void notAPdfIsRejected() {
        ResponseEntity<Map> response = submit(silincahKey, submitMetadata(), "not a pdf".getBytes());
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().get("field")).isEqualTo("file");
    }

    // ------------------------------------------------------------------ authentication and scope

    @Test
    void missingOrInvalidKeyIs401() {
        ResponseEntity<Map> none = sign.post().uri("/api/v1/documents")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(Http.multipart(submitMetadata(), Fixtures.pdf(1)))
                .retrieve().toEntity(Map.class);
        assertThat(none.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(none.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);

        assertThat(submit("tq_not-a-real-key", submitMetadata()).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void revokedKeyIs401() {
        var issued = apiClientService.create("revoked-" + UUID.randomUUID().toString().substring(0, 8),
                Set.of(letterType), Set.of(kaprodi.getUsername()), "test");
        apiClientService.revoke(issued.client().getId(), "test", null);
        assertThat(submit(issued.apiKey(), submitMetadata()).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void documentTypeOutsideKeyScopeIs403() {
        Map<String, Object> metadata = submitMetadata();
        metadata.put("documentType", memoType);
        assertThat(submit(silincahKey, metadata).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void signerOutsideKeyScopeIs403() {
        Map<String, Object> metadata = submitMetadata();
        metadata.put("signers", List.of(Map.of("username", outsider.getUsername(), "signaturePlacement", BOX)));
        assertThat(submit(silincahKey, metadata).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void otherClientsDocumentIs404() {
        String id = (String) submit(silincahKey, submitMetadata()).getBody().get("id");
        assertThat(get(kioskKey, "/api/v1/documents/" + id, Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void otherClientsExternalReferenceIs409() {
        Map<String, Object> metadata = submitMetadata();
        submit(silincahKey, metadata);
        Map<String, Object> kioskMetadata = signNowMetadata();
        kioskMetadata.put("externalReference", metadata.get("externalReference"));
        assertThat(signNow(kioskKey, kioskMetadata).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    // ------------------------------------------------------------------ pattern B

    @Test
    void signNowReturnsSignedPdf() {
        Map<String, Object> metadata = signNowMetadata();
        byte[] original = Fixtures.pdf(1);
        ResponseEntity<byte[]> response = signNow(kioskKey, metadata, original);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PDF);
        String id = response.getHeaders().getFirst(DocumentApiController.HEADER_DOCUMENT_ID);
        assertThat(response.getHeaders().getFirst(DocumentApiController.HEADER_DOCUMENT_CODE)).matches("TQ-\\d{4}-\\d{5}");
        String verificationUrl = response.getHeaders().getFirst(DocumentApiController.HEADER_VERIFICATION_URL);
        assertThat(verificationUrl).startsWith("https://verify.test.local/d/");
        assertThat(Fixtures.readQrCode(response.getBody())).isEqualTo(verificationUrl);
        assertThat(verificationService.verifyPdf(response.getBody()).valid()).isTrue();

        ResponseEntity<Map> doc = get(kioskKey, "/api/v1/documents/" + id, Map.class);
        assertThat(doc.getBody().get("status")).isEqualTo("SIGNED");

        ResponseEntity<byte[]> repeat = signNow(kioskKey, metadata, original);
        assertThat(repeat.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(repeat.getHeaders().getFirst(DocumentApiController.HEADER_DOCUMENT_ID)).isEqualTo(id);
        assertThat(repeat.getBody()).isEqualTo(response.getBody());
    }

    @Test
    void signNowRequiresRequestedBy() {
        Map<String, Object> metadata = signNowMetadata();
        metadata.remove("requestedBy");
        ResponseEntity<byte[]> response = signNow(kioskKey, metadata, Fixtures.pdf(1));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void signNowWithKeyNotBoundToClientIs403() {
        Map<String, Object> metadata = signNowMetadata();
        metadata.put("institutionalKey", kaprodi.getUsername());
        assertThat(signNow(kioskKey, metadata, Fixtures.pdf(1)).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void revokeShowsRevokedAndKeepsPdf() {
        ResponseEntity<byte[]> signed = signNow(kioskKey, signNowMetadata(), Fixtures.pdf(1));
        String id = signed.getHeaders().getFirst(DocumentApiController.HEADER_DOCUMENT_ID);

        ResponseEntity<Map> revoked = sign.post().uri("/api/v1/documents/{id}/revoke", id)
                .header("X-API-Key", kioskKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("reason", "Dicetak ulang, salinan hilang"))
                .retrieve().toEntity(Map.class);
        assertThat(revoked.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(revoked.getBody().get("status")).isEqualTo("REVOKED");
        assertThat(revoked.getBody().get("revocationReason")).isEqualTo("Dicetak ulang, salinan hilang");
        assertThat(revoked.getBody().get("revokedAt")).isNotNull();

        assertThat(get(kioskKey, "/api/v1/documents/" + id + "/signed.pdf", byte[].class).getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }

    // ------------------------------------------------------------------ host routing

    @Test
    void apiIsNotServedOnVerifyHostAndUnknownHostIsRejected() {
        RestClient verify = Http.client(port, "verify.test.local");
        RestClient unknown = Http.client(port, "tawqi.example.com");

        assertThat(verify.get().uri("/api/v1/documents/" + UUID.randomUUID()).header("X-API-Key", kioskKey)
                .retrieve().toBodilessEntity().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(unknown.get().uri("/api/v1/documents/" + UUID.randomUUID()).header("X-API-Key", kioskKey)
                .retrieve().toBodilessEntity().getStatusCode().value()).isEqualTo(421);
        assertThat(sign.get().uri("/d/anything").retrieve().toBodilessEntity().getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    // ------------------------------------------------------------------ helpers

    private Map<String, Object> submitMetadata() {
        Map<String, Object> m = new HashMap<>();
        m.put("externalReference", "silincah:surat:" + UUID.randomUUID());
        m.put("documentType", letterType);
        m.put("title", "Surat Pengantar Magang - PT Contoh");
        m.put("subject", Map.of("name", "Aisyah", "identifier", "2021110001", "identifierLabel", "NIM"));
        m.put("issueDate", "2026-11-26");
        m.put("signers", List.of(Map.of("username", kaprodi.getUsername(), "signaturePlacement", BOX)));
        m.put("workflow", "SINGLE");
        m.put("callbackUrl", "https://silincah.test.local/api/tawqi/callback");
        return m;
    }

    private Map<String, Object> signNowMetadata() {
        Map<String, Object> m = new HashMap<>();
        m.put("externalReference", "kiosk:kiosk-01:" + UUID.randomUUID() + ":1");
        m.put("documentType", letterType);
        m.put("title", "Surat Keterangan Aktif Kuliah");
        m.put("subject", Map.of("name", "Aisyah", "identifier", "2021110001", "identifierLabel", "NIM"));
        m.put("issueDate", "2026-11-26");
        m.put("institutionalKey", kiosk.getUsername());
        m.put("requestedBy", Map.of("user", "2021110001", "unit", "kiosk-01"));
        m.put("signaturePlacement", BOX);
        return m;
    }

    private ResponseEntity<Map> submit(String apiKey, Map<String, Object> metadata) {
        return submit(apiKey, metadata, Fixtures.pdf(1));
    }

    private ResponseEntity<Map> submit(String apiKey, Map<String, Object> metadata, byte[] pdf) {
        return sign.post().uri("/api/v1/documents")
                .header("X-API-Key", apiKey)
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(Http.multipart(metadata, pdf))
                .retrieve().toEntity(Map.class);
    }

    private ResponseEntity<byte[]> signNow(String apiKey, Map<String, Object> metadata) {
        return signNow(apiKey, metadata, Fixtures.pdf(1));
    }

    private ResponseEntity<byte[]> signNow(String apiKey, Map<String, Object> metadata, byte[] pdf) {
        return sign.post().uri("/api/v1/documents/sign-now")
                .header("X-API-Key", apiKey)
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(Http.multipart(metadata, pdf))
                .retrieve().toEntity(byte[].class);
    }

    private <T> ResponseEntity<T> get(String apiKey, String path, Class<T> type) {
        return sign.get().uri(path).header("X-API-Key", apiKey).retrieve().toEntity(type);
    }
}
