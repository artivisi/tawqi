package id.artivisi.tawqi.sandbox;

import static org.assertj.core.api.Assertions.assertThat;

import id.artivisi.tawqi.TawqiTestConfig;
import id.artivisi.tawqi.domain.Document;
import id.artivisi.tawqi.domain.DocumentStatus;
import id.artivisi.tawqi.repository.DocumentRepository;
import id.artivisi.tawqi.repository.PortalAccountRepository;
import id.artivisi.tawqi.repository.SignerCertificateRepository;
import id.artivisi.tawqi.repository.SignerRepository;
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
import org.springframework.transaction.support.TransactionTemplate;

/** The stmik seed pack loads into an empty installation and produces real, verifiable documents. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TawqiTestConfig.class)
// test last: its values (hosts, OpenBao mounts, logo) win over the sandbox profile's.
@ActiveProfiles(profiles = {"sandbox", "test"}, inheritProfiles = false)
class SandboxSeedTest {

    private static final Path PACK = Path.of("src/test/resources/demo/stmik/seed.yml");

    @DynamicPropertySource
    static void demo(DynamicPropertyRegistry r) {
        r.add("tawqi.sandbox.pack", PACK::toString);
        r.add("management.server.port", () -> "0");
        r.add("tawqi.sandbox.set-up-open-bao", () -> "false");
        r.add("tawqi.portal.allowed-email-domains", () -> "test.local,demo.invalid");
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
    @Autowired
    private SignerRepository signerRepository;
    @Autowired
    private SignerCertificateRepository certificateRepository;
    @Autowired
    private PortalAccountRepository accountRepository;
    @Autowired
    private TransactionTemplate tx;

    @Test
    void seedProducesEveryStatusWithValidSignatures() throws Exception {
        Map<String, Document> byRef = documentRepository.findAll().stream()
                .collect(Collectors.toMap(Document::getExternalReference, Function.identity()));

        assertThat(byRef).hasSize(15);
        assertThat(byRef.get("siakad:surat:demo-0001").getStatus()).isEqualTo(DocumentStatus.SIGNED);
        assertThat(byRef.get("siakad:surat:demo-0002").getStatus()).isEqualTo(DocumentStatus.PENDING);
        assertThat(byRef.get("siakad:surat:demo-0003").getStatus()).isEqualTo(DocumentStatus.REJECTED);
        assertThat(byRef.get("siakad:surat:demo-0004").getStatus()).isEqualTo(DocumentStatus.REVOKED);
        assertThat(byRef.get("siakad:memo:demo-0006").getStatus()).isEqualTo(DocumentStatus.PENDING);
        assertThat(byRef.get("kiosk:kiosk-01:demo:1").getRequestedByUnit()).isEqualTo("kiosk-01");
        assertThat(byRef.get("kiosk:kiosk-01:demo:2").getStatus()).isEqualTo(DocumentStatus.REVOKED);

        tx.executeWithoutResult(st -> {
            assertThat(signerRepository.findByUsernameAndDeletedAtIsNull("waket2").orElseThrow().getHolders()).isEmpty();
            var kaprodi = signerRepository.findByUsernameAndDeletedAtIsNull("kaprodi.si").orElseThrow().getHolders();
            assertThat(kaprodi).hasSize(2);
            assertThat(kaprodi).filteredOn(h -> h.getEndedAt() != null).singleElement()
                    .extracting(h -> h.getPortalAccount().getEmail()).isEqualTo("ahmad.fauzan@demo.invalid");
            assertThat(certificateRepository.findAll()).filteredOn(c -> c.getHolder() != null
                    && c.getHolder().getSigner().getUsername().equals("kaprodi.ti")).isEmpty();
        });
        assertThat(accountRepository.findByEmail("ahmad.fauzan@demo.invalid").orElseThrow().isAdmin()).isTrue();
        assertThat(accountRepository.findByEmail("tik@demo.invalid").orElseThrow().isAdmin()).isTrue();

        for (String ref : List.of("siakad:surat:demo-0001", "siakad:memo:demo-0005", "pmb:pendaftar:demo-0008",
                "kiosk:kiosk-01:demo:1")) {
            var result = verificationService.verifyPdf(signingService.signedPdf(byRef.get(ref)));
            assertThat(result.valid()).as(ref).isTrue();
        }
        assertThat(verificationService.verifyPdf(signingService.signedPdf(byRef.get("siakad:memo:demo-0005")))
                .signatures()).hasSize(2);

        var verify = Http.client(port, "verify.test.local");
        assertThat(verify.get().uri("/d/" + byRef.get("siakad:surat:demo-0001").getVerificationToken())
                .retrieve().toEntity(String.class).getBody()).contains("Aisyah Putri Rahmawati", "Sah");

        String kioskKey = SandboxSeeder.load(PACK).apiClients().stream()
                .filter(c -> c.name().equals("kiosk")).findFirst().orElseThrow().apiKey();
        assertThat(apiClientService.authenticate(kioskKey)).isPresent();
        var api = Http.client(port, "sign.test.local");
        assertThat(api.get().uri("/api/v1/documents/" + byRef.get("kiosk:kiosk-01:demo:1").getId())
                .header("X-API-Key", kioskKey).retrieve().toBodilessEntity().getStatusCode()).isEqualTo(HttpStatus.OK);
    }
}
