package id.artivisi.tawqi.api;

import static org.assertj.core.api.Assertions.assertThat;

import id.artivisi.tawqi.TawqiTestConfig;
import id.artivisi.tawqi.domain.AuditEntry;
import id.artivisi.tawqi.domain.MailMessage;
import id.artivisi.tawqi.domain.PortalAccount;
import id.artivisi.tawqi.repository.AuditEntryRepository;
import id.artivisi.tawqi.repository.MailMessageRepository;
import id.artivisi.tawqi.repository.PortalAccountRepository;
import id.artivisi.tawqi.service.AdminApiTokenService;
import id.artivisi.tawqi.service.AdminService;
import id.artivisi.tawqi.service.ApiClientService;
import id.artivisi.tawqi.support.Fixtures;
import id.artivisi.tawqi.support.Http;
import java.time.LocalDate;
import java.time.ZoneId;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;

/** Admin API (issue #4): positions and appointments with a personal admin token. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TawqiTestConfig.class)
@ActiveProfiles("test")
@SuppressWarnings({"rawtypes", "unchecked"})
class AdminApiTest {

    private static final ZoneId JAKARTA = ZoneId.of("Asia/Jakarta");

    @LocalServerPort
    private int port;
    @Autowired
    private Fixtures fixtures;
    @Autowired
    private AdminService adminService;
    @Autowired
    private AdminApiTokenService tokenService;
    @Autowired
    private ApiClientService apiClientService;
    @Autowired
    private PortalAccountRepository accountRepository;
    @Autowired
    private MailMessageRepository mailRepository;
    @Autowired
    private AuditEntryRepository auditRepository;
    @Autowired
    private JdbcTemplate jdbc;

    private RestClient sign;
    private String id;
    private String adminEmail;
    private PortalAccount admin;
    private String token;
    private String letterType;
    private String appName;
    private String appKey;

    @BeforeEach
    void setUp() {
        sign = Http.client(port, "sign.test.local");
        id = UUID.randomUUID().toString().substring(0, 8);
        adminEmail = "admin." + id + "@test.local";
        admin = adminService.grantAdmin(adminEmail, "test", null);
        token = tokenService.issue(admin.getId(), "Claude Code, SK uji", 2, "127.0.0.1").value();
        letterType = fixtures.documentType("SURAT_PENGANTAR_MAGANG", "Surat Pengantar Magang");
        appName = "silincah-" + id;
        appKey = apiClientService.create(appName, Set.of(letterType), Set.of(), "test").apiKey();
    }

    /** A folder run: create the position, check each SK, appoint, rerun safely. */
    @Test
    void createPositionCheckAndAppointFromSk() {
        String code = "kaprodi-" + id;
        ResponseEntity<Map> created = post("/api/v1/admin/positions", Map.of("code", code,
                "title", "Koordinator Program Studi Sistem Informasi", "documentTypes", List.of(letterType),
                "applications", List.of(appName)));
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(created.getBody()).containsEntry("code", code)
                .containsEntry("documentTypes", List.of(letterType)).containsEntry("applications", List.of(appName));

        List<Map> positions = sign.get().uri("/api/v1/admin/positions").header("Authorization", "Bearer " + token)
                .retrieve().body(List.class);
        assertThat(positions).anySatisfy(p -> assertThat(p.get("code")).isEqualTo(code));

        String email = "endy." + id + "@test.local";
        Map<String, Object> sk = appointment(code, email);
        byte[] skPdf = Fixtures.pdf(1);

        ResponseEntity<Map> check = multipart("/api/v1/admin/appointments/check", sk, skPdf);
        assertThat(check.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(check.getBody()).containsEntry("outcome", "APPOINT").containsEntry("email", email)
                .containsEntry("accountExists", false);
        assertThat(accountRepository.findByEmail(email)).isEmpty();
        assertThat(mailRepository.findByRecipientOrderByCreatedAtAsc(email)).isEmpty();

        ResponseEntity<Map> appointed = multipart("/api/v1/admin/appointments", sk, skPdf);
        assertThat(appointed.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(appointed.getBody()).containsEntry("position", code).containsEntry("email", email)
                .containsEntry("nip", "017.189").containsEntry("nidn", "0408067907")
                .containsEntry("status", "PENDING_ACTIVATION");
        UUID holderId = UUID.fromString((String) appointed.getBody().get("id"));
        assertThat(appointed.getHeaders().getLocation()).hasToString("/api/v1/admin/holders/" + holderId);
        assertThat(mailRepository.findByRecipientOrderByCreatedAtAsc(email))
                .singleElement().satisfies(m -> assertThat(m.getKind()).isEqualTo(MailMessage.Kind.ACTIVATION_INVITE));

        // Rerun over the same folder: same holder, nothing new.
        ResponseEntity<Map> again = multipart("/api/v1/admin/appointments", sk, skPdf);
        assertThat(again.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(again.getBody()).containsEntry("id", holderId.toString());
        assertThat(multipart("/api/v1/admin/appointments/check", sk, skPdf).getBody())
                .containsEntry("outcome", "ALREADY_APPOINTED");
        assertThat(mailRepository.findByRecipientOrderByCreatedAtAsc(email)).hasSize(1);

        // Audited as the admin, and against the token.
        assertThat(auditRepository.findByEntityTypeAndEntityIdOrderByCreatedAtDesc("PositionHolder", holderId))
                .anySatisfy(e -> {
                    assertThat(e.getAction()).isEqualTo("APPOINTED");
                    assertThat(e.getActor()).isEqualTo(adminEmail);
                });
        UUID tokenId = jdbc.queryForObject("select id from admin_api_tokens where portal_account_id = ?",
                UUID.class, admin.getId());
        assertThat(auditRepository.findByEntityTypeAndEntityIdOrderByCreatedAtDesc("AdminApiToken", tokenId))
                .filteredOn(e -> e.getAction().equals("USED"))
                .extracting(AuditEntry::getDetails)
                .anySatisfy(d -> assertThat(d).containsEntry("action", "APPOINTED")
                        .containsEntry("entityId", holderId.toString()).containsEntry("channel", "api"));

        ResponseEntity<Map> corrected = post("/api/v1/admin/holders/" + holderId + "/identifiers",
                Map.of("nip", "017.190", "nidn", "0408067907", "reason", "Salah ketik NIP"));
        assertThat(corrected.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(corrected.getBody()).containsEntry("nip", "017.190").containsEntry("status", "PENDING_ACTIVATION");

        ResponseEntity<Map> ended = post("/api/v1/admin/holders/" + holderId + "/end",
                Map.of("reason", "Dimutasi ke unit lain"));
        assertThat(ended.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(ended.getBody()).containsEntry("status", "ENDED");
        assertThat(post("/api/v1/admin/holders/" + holderId + "/end", Map.of("reason", "Lagi")).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        assertThat(auditRepository.findByEntityTypeAndEntityIdOrderByCreatedAtDesc("PositionHolder", holderId))
                .anySatisfy(e -> {
                    assertThat(e.getAction()).isEqualTo("ENDED");
                    assertThat(e.getActor()).isEqualTo(adminEmail);
                });
    }

    @Test
    void refusalsNameTheField() {
        String code = "kaak-" + id;
        post("/api/v1/admin/positions", Map.of("code", code, "title", "Kepala BAAK",
                "documentTypes", List.of(letterType), "applications", List.of()));

        assertField(multipart("/api/v1/admin/appointments/check", appointment("nope-" + id, "a." + id + "@test.local"),
                Fixtures.pdf(1)), HttpStatus.BAD_REQUEST, "position");
        assertField(multipart("/api/v1/admin/appointments/check", appointment(code, "a." + id + "@example.com"),
                Fixtures.pdf(1)), HttpStatus.BAD_REQUEST, "email");
        Map<String, Object> unnamed = appointment(code, "a." + id + "@test.local");
        unnamed.put("emailNamedInSk", false);
        assertField(multipart("/api/v1/admin/appointments/check", unnamed, Fixtures.pdf(1)),
                HttpStatus.BAD_REQUEST, "emailNamedInSk");
        assertField(post("/api/v1/admin/positions", Map.of("code", "x-" + id, "title", "X",
                "documentTypes", List.of("NO_SUCH_TYPE"), "applications", List.of())),
                HttpStatus.BAD_REQUEST, "documentTypes[0]");

        // A second SK for the same term overlaps the first holder.
        assertThat(multipart("/api/v1/admin/appointments", appointment(code, "a." + id + "@test.local"),
                Fixtures.pdf(1)).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(multipart("/api/v1/admin/appointments", appointment(code, "b." + id + "@test.local"),
                Fixtures.pdf(1)).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void onlyAValidTokenOfACurrentAdminIsAccepted() {
        assertThat(sign.get().uri("/api/v1/admin/positions").retrieve().toEntity(Map.class).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(sign.get().uri("/api/v1/admin/positions").header("X-API-Key", appKey)
                .retrieve().toEntity(Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(sign.get().uri("/api/v1/positions").header("Authorization", "Bearer " + token)
                .retrieve().toEntity(Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(status(token)).isEqualTo(HttpStatus.OK);

        String expired = tokenService.issue(admin.getId(), "expired", 1, null).value();
        jdbc.update("update admin_api_tokens set expires_at = now() - interval '1 minute' where token_prefix = ?",
                expired.substring(0, 12));
        assertThat(status(expired)).isEqualTo(HttpStatus.UNAUTHORIZED);

        var revoked = tokenService.issue(admin.getId(), "revoked", 1, null);
        tokenService.revoke(revoked.token().getId(), adminEmail, null);
        assertThat(status(revoked.value())).isEqualTo(HttpStatus.UNAUTHORIZED);

        // The owner loses the admin role: the token stops working.
        adminService.grantAdmin("other." + id + "@test.local", "test", null);
        adminService.revokeAdmin(admin.getId(), "other." + id + "@test.local", null);
        assertThat(status(token)).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    /** An application credential reaches the holder endpoints only, and is audited under its client name. */
    @Test
    void applicationCredentialReachesHolderEndpointsOnly() {
        String code = "kabag-" + id;
        post("/api/v1/admin/positions", Map.of("code", code, "title", "Kepala Bagian",
                "documentTypes", List.of(letterType), "applications", List.of()));
        String govName = "tata-kelola-" + id;
        String govKey = apiClientService.create(govName, Set.of(), Set.of(), "test").apiKey();

        // An API client without holder-admin is refused everywhere on the admin API.
        assertThat(asApplication(govKey, "/api/v1/admin/positions")).isEqualTo(HttpStatus.UNAUTHORIZED);
        apiClientService.grantHolderAdmin(govName, "test");
        assertThat(asApplication(govKey, "/api/v1/admin/positions")).isEqualTo(HttpStatus.OK);

        String email = "holder." + id + "@test.local";
        ResponseEntity<Map> appointed = sign.post().uri("/api/v1/admin/appointments")
                .header("Authorization", "Bearer " + govKey).contentType(MediaType.MULTIPART_FORM_DATA)
                .body(Http.multipart(appointment(code, email), Fixtures.pdf(1), "skFile"))
                .retrieve().toEntity(Map.class);
        assertThat(appointed.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        UUID holderId = UUID.fromString((String) appointed.getBody().get("id"));
        assertThat(auditRepository.findByEntityTypeAndEntityIdOrderByCreatedAtDesc("PositionHolder", holderId))
                .anySatisfy(e -> {
                    assertThat(e.getAction()).isEqualTo("APPOINTED");
                    assertThat(e.getActor()).isEqualTo("client:" + govName);
                });

        // Positions, document types and the like stay with admins.
        ResponseEntity<Map> createPosition = sign.post().uri("/api/v1/admin/positions")
                .header("Authorization", "Bearer " + govKey).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("code", "x-" + id, "title", "X", "documentTypes", List.of(), "applications", List.of()))
                .retrieve().toEntity(Map.class);
        assertThat(createPosition.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        ResponseEntity<Map> ended = sign.post().uri("/api/v1/admin/holders/" + holderId + "/end")
                .header("Authorization", "Bearer " + govKey).contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("reason", "Dimutasi")).retrieve().toEntity(Map.class);
        assertThat(ended.getStatusCode()).isEqualTo(HttpStatus.OK);

        // Revoked: no longer accepted.
        UUID clientId = jdbc.queryForObject("select id from api_clients where name = ?", UUID.class, govName);
        apiClientService.revoke(clientId, "test", null);
        assertThat(asApplication(govKey, "/api/v1/admin/positions")).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    private HttpStatus asApplication(String key, String path) {
        return HttpStatus.valueOf(sign.get().uri(path).header("Authorization", "Bearer " + key)
                .retrieve().toEntity(String.class).getStatusCode().value());
    }

    private Map<String, Object> appointment(String position, String email) {
        LocalDate today = LocalDate.now(JAKARTA);
        Map<String, Object> m = new HashMap<>();
        m.put("position", position);
        m.put("email", email);
        m.put("displayName", "Endy Muhardin, S.T., M.E.");
        m.put("nip", "017.189");
        m.put("nidn", "0408067907");
        m.put("skNumber", "UJI/" + id + "/SK/XII/2026");
        m.put("skDate", today.toString());
        m.put("termStart", today.toString());
        m.put("termEnd", today.plusYears(1).toString());
        m.put("emailNamedInSk", true);
        m.put("acting", false);
        return m;
    }

    private static void assertField(ResponseEntity<Map> response, HttpStatus status, String field) {
        assertThat(response.getStatusCode()).isEqualTo(status);
        assertThat(response.getBody()).containsEntry("field", field);
    }

    private HttpStatus status(String bearer) {
        return HttpStatus.valueOf(sign.get().uri("/api/v1/admin/positions").header("Authorization", "Bearer " + bearer)
                .retrieve().toEntity(String.class).getStatusCode().value());
    }

    private ResponseEntity<Map> post(String path, Map<String, Object> body) {
        return sign.post().uri(path).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).body(body).retrieve().toEntity(Map.class);
    }

    private ResponseEntity<Map> multipart(String path, Map<String, Object> metadata, byte[] skPdf) {
        return sign.post().uri(path).header("Authorization", "Bearer " + token)
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(Http.multipart(metadata, skPdf, "skFile"))
                .retrieve().toEntity(Map.class);
    }
}
