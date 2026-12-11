package id.artivisi.tawqi.sandbox;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import id.artivisi.tawqi.domain.PositionHolder;
import id.artivisi.tawqi.repository.PositionHolderRepository;
import id.artivisi.tawqi.service.AdminApiTokenService;
import id.artivisi.tawqi.service.Totp;
import id.artivisi.tawqi.support.Fixtures;
import id.artivisi.tawqi.support.Http;
import id.artivisi.tawqi.ui.PlaywrightTestBase;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

/**
 * A client application's integration test against a sandbox (tawqi#5): the pack's fixed API key
 * submits, and each official signs through the portal with a code computed from the pack's TOTP
 * secret, the same path an official uses.
 */
// test last: its values (hosts, OpenBao mounts, logo) win over the sandbox profile's.
@ActiveProfiles(profiles = {"sandbox", "test"}, inheritProfiles = false)
@TestPropertySource(properties = {
        "tawqi.sandbox.pack=docker/sandbox/pack.example.yml",
        "management.server.port=0",
        "tawqi.sandbox.set-up-open-bao=false",
        "tawqi.portal.allowed-email-domains=test.local,klien.invalid"})
class SandboxClientPackTest extends PlaywrightTestBase {

    private static final Path PACK = Path.of("docker/sandbox/pack.example.yml");
    private static final String DOMAIN = "klien.invalid";

    @Autowired
    private SandboxSeeder seeder;
    @Autowired
    private AdminApiTokenService adminApiTokenService;
    @Autowired
    private PositionHolderRepository holderRepository;

    private final SandboxPack pack = SandboxSeeder.load(PACK);

    @Test
    void seededForTheClient() {
        assertThat(adminApiTokenService.authenticate(pack.adminTokens().getFirst().token())).isPresent();

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> positions = Http.client(port, SIGN_HOST).get().uri("/api/v1/positions")
                .header("X-API-Key", apiKey()).retrieve().body(List.class);
        assertThat(positions).extracting(p -> p.get("code") + ":" + ((Map<?, ?>) p.get("holder")).get("activated"))
                .containsExactly("kaprodi.ti:false", "ketua:true", "wk1:true");

        long holders = holderRepository.count();
        seeder.run(null);
        assertThat(holderRepository.count()).as("a restart leaves the seeded data as it is").isEqualTo(holders);
        assertThat(holderRepository.findAll()).extracting(PositionHolder::getDisplayName)
                .contains("Dr. Sari Wulandari, M.M.", "Bayu Pratama, M.Kom.");
    }

    @Test
    void officialsSignThroughThePortalInAnyOrder() {
        String id = submit(List.of("ketua", "wk1"));

        signAs("wk1", id);
        context.close();
        context = browser.newContext(contextOptions());
        page = context.newPage();
        signAs("ketua", id);

        @SuppressWarnings("unchecked")
        Map<String, Object> doc = Http.client(port, SIGN_HOST).get().uri("/api/v1/documents/" + id)
                .header("X-API-Key", apiKey()).retrieve().body(Map.class);
        assertThat(doc.get("status")).isEqualTo("SIGNED");
    }

    @Test
    void officialRejectsThroughThePortal() {
        String id = submit(List.of("ketua", "wk1"));

        page.navigate(signUrl("/dokumen/" + id));
        login("ketua");
        page.fill("[data-tawqi=reject-reason]", "Daftar hadir belum lengkap");
        page.click("[data-tawqi=reject-submit]");

        assertThat(page.locator("[data-status=rejected]")).isVisible();
    }

    @Test
    void positionWithoutActivatedHolderIsRefused() {
        var response = Http.client(port, SIGN_HOST).post().uri("/api/v1/documents")
                .header("X-API-Key", apiKey())
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(Http.multipart(metadata(List.of("kaprodi.ti")), Fixtures.pdf(1)))
                .retrieve().toEntity(Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    private void signAs(String position, String documentId) {
        page.navigate(signUrl("/dokumen/" + documentId));
        login(position);
        page.check("[data-tawqi=sign-confirm]");
        page.fill("[data-tawqi=sign-code]", Totp.code(holder(position).totpSecret(), Totp.step(Instant.now())));
        page.click("[data-tawqi=sign-submit]");
        assertThat(page.locator("[data-status=signed]")).isVisible();
    }

    private void login(String position) {
        String email = holder(position).email();
        oidcLogin("sub-" + email, email, true, DOMAIN);
        page.waitForURL("**/dokumen/**");
    }

    private SandboxPack.HolderSeed holder(String position) {
        return pack.signers().stream().filter(s -> s.username().equals(position)).findFirst().orElseThrow()
                .holders().getFirst();
    }

    private String apiKey() {
        return pack.apiClients().getFirst().apiKey();
    }

    private String submit(List<String> positions) {
        var response = Http.client(port, SIGN_HOST).post().uri("/api/v1/documents")
                .header("X-API-Key", apiKey())
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(Http.multipart(metadata(positions), Fixtures.pdf(1)))
                .retrieve().toEntity(Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return String.valueOf(response.getBody().get("id"));
    }

    private static Map<String, Object> metadata(List<String> positions) {
        List<Map<String, Object>> boxes = List.of(
                Map.of("page", -1, "x", 380, "y", 90, "width", 180, "height", 70),
                Map.of("page", -1, "x", 50, "y", 90, "width", 180, "height", 70));
        List<Map<String, Object>> signers = new ArrayList<>();
        for (int i = 0; i < positions.size(); i++) {
            signers.add(Map.of("username", positions.get(i), "signaturePlacement", boxes.get(i)));
        }
        return Map.of(
                "externalReference", "klien-uji:ba:" + UUID.randomUUID(),
                "documentType", "BA_UJI",
                "title", "Berita Acara Rapat Uji",
                "subject", Map.of("name", "Rapat Pimpinan"),
                "issueDate", "2026-12-11",
                "signers", signers,
                "workflow", positions.size() == 1 ? "SINGLE" : "ANY_ORDER",
                "callbackUrl", "https://klien.test.local/tawqi/webhook");
    }
}
