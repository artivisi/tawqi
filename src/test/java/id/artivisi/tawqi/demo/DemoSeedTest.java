package id.artivisi.tawqi.demo;

import static org.assertj.core.api.Assertions.assertThat;

import id.artivisi.tawqi.TawqiTestConfig;
import id.artivisi.tawqi.domain.Document;
import id.artivisi.tawqi.domain.DocumentStatus;
import id.artivisi.tawqi.repository.DocumentRepository;
import id.artivisi.tawqi.service.ApiClientService;
import id.artivisi.tawqi.service.SigningService;
import id.artivisi.tawqi.service.VerificationService;
import id.artivisi.tawqi.support.Http;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** The stmik seed pack loads into an empty installation and produces real, verifiable documents. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TawqiTestConfig.class)
@ActiveProfiles({"test", "demo"})
class DemoSeedTest {

    private static final Path CREDENTIALS = Path.of("target", "demo-credentials-" + UUID.randomUUID() + ".txt");

    @DynamicPropertySource
    static void demo(DynamicPropertyRegistry r) {
        r.add("tawqi.demo.pack", () -> "stmik");
        r.add("tawqi.demo.credentials-file", CREDENTIALS::toString);
    }

    @LocalServerPort
    private int port;
    @Autowired
    private DocumentRepository documentRepository;
    @Autowired
    private SigningService signingService;
    @Autowired
    private VerificationService verificationService;
    @Autowired
    private ApiClientService apiClientService;

    @Test
    void seedProducesEveryStatusWithValidSignatures() throws Exception {
        Map<String, Document> byRef = documentRepository.findAll().stream()
                .collect(Collectors.toMap(Document::getExternalReference, Function.identity()));

        assertThat(byRef).hasSize(9);
        assertThat(byRef.get("silincah:surat:demo-0001").getStatus()).isEqualTo(DocumentStatus.SIGNED);
        assertThat(byRef.get("silincah:surat:demo-0002").getStatus()).isEqualTo(DocumentStatus.PENDING);
        assertThat(byRef.get("silincah:surat:demo-0003").getStatus()).isEqualTo(DocumentStatus.REJECTED);
        assertThat(byRef.get("silincah:surat:demo-0004").getStatus()).isEqualTo(DocumentStatus.REVOKED);
        assertThat(byRef.get("silincah:memo:demo-0006").getStatus()).isEqualTo(DocumentStatus.PENDING);
        assertThat(byRef.get("kiosk:kiosk-01:demo:1").getRequestedByUnit()).isEqualTo("kiosk-01");

        for (String ref : List.of("silincah:surat:demo-0001", "silincah:memo:demo-0005", "spmb:pendaftar:demo-0008",
                "kiosk:kiosk-01:demo:1")) {
            var result = verificationService.verifyPdf(signingService.signedPdf(byRef.get(ref)));
            assertThat(result.valid()).as(ref).isTrue();
        }
        assertThat(verificationService.verifyPdf(signingService.signedPdf(byRef.get("silincah:memo:demo-0005")))
                .signatures()).hasSize(2);

        var verify = Http.client(port, "verify.test.local");
        assertThat(verify.get().uri("/d/" + byRef.get("silincah:surat:demo-0001").getVerificationToken())
                .retrieve().toEntity(String.class).getBody()).contains("Aisyah Putri Rahmawati", "Sah");

        List<String> credentials = Files.readAllLines(CREDENTIALS);
        assertThat(credentials).hasSize(6);
        String kioskKey = credentials.stream().filter(l -> l.startsWith("kiosk.api-key=")).findFirst().orElseThrow()
                .substring("kiosk.api-key=".length());
        assertThat(apiClientService.authenticate(kioskKey)).isPresent();
        var api = Http.client(port, "sign.test.local");
        assertThat(api.get().uri("/api/v1/documents/" + byRef.get("kiosk:kiosk-01:demo:1").getId())
                .header("X-API-Key", kioskKey).retrieve().toBodilessEntity().getStatusCode()).isEqualTo(HttpStatus.OK);
    }
}
