package id.artivisi.tawqi.api;

import static org.assertj.core.api.Assertions.assertThat;

import id.artivisi.tawqi.TawqiTestConfig;
import id.artivisi.tawqi.service.LogText;
import id.artivisi.tawqi.support.Http;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;

/** A refused credential is logged by fingerprint, never as the key or any part of it. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TawqiTestConfig.class)
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class CredentialLoggingTest {

    @LocalServerPort
    private int port;

    @Test
    void refusedApiKeyAndAdminTokenAreLoggedByFingerprint(CapturedOutput output) {
        var sign = Http.client(port, "sign.test.local");
        // Built at run time: a literal of the key format would trip the secret scanner.
        String apiKey = "tq_" + "A".repeat(43);
        String adminToken = "tqa_" + "B".repeat(43);

        assertThat(sign.get().uri("/api/v1/documents/00000000-0000-0000-0000-000000000000")
                .header("X-API-Key", apiKey).retrieve().toBodilessEntity().getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(sign.get().uri("/api/v1/admin/positions")
                .header("Authorization", "Bearer " + adminToken).retrieve().toBodilessEntity().getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);

        assertThat(output.getAll())
                .contains("Invalid or revoked API key (fingerprint " + LogText.fingerprint(apiKey) + ")")
                .contains("Invalid, expired or revoked admin credential (fingerprint " + LogText.fingerprint(adminToken) + ")")
                .doesNotContain("tq_AAAA").doesNotContain("tqa_BBBB");
    }

    /** Purely computational: no dependencies. */
    @Test
    void controlCharactersCannotForgeALogLine() {
        assertThat(LogText.clean("a\r\nb\tc\u0000d")).isEqualTo("a__b_c_d");
        assertThat(LogText.fingerprint("tq_x")).hasSize(8).matches("[0-9a-f]{8}");
    }
}
