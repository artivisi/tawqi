package id.artivisi.tawqi.provision;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.artivisi.tawqi.TawqiTestConfig;
import id.artivisi.tawqi.domain.ApiClient;
import id.artivisi.tawqi.domain.DocumentType;
import id.artivisi.tawqi.repository.ApiClientRepository;
import id.artivisi.tawqi.repository.DocumentTypeRepository;
import id.artivisi.tawqi.service.ApiClientService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/** The provision profile loads document types and an API client and writes usable credentials once. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Import(TawqiTestConfig.class)
@ActiveProfiles({"test", "provision"})
class ProvisionRunnerTest {

    private static final Path DIR = Path.of("target", "provision-" + UUID.randomUUID());
    private static final Path FILE = DIR.resolve("provision.yml");
    private static final Path CREDENTIALS = DIR.resolve("credentials.env");

    @DynamicPropertySource
    static void provision(DynamicPropertyRegistry r) throws IOException {
        Files.createDirectories(DIR);
        Files.writeString(FILE, """
                provision:
                  document-types:
                    - code: PROV_SURAT
                      name: Surat Uji
                    - code: PROV_PENGUMUMAN
                      name: Pengumuman Uji
                  api-clients:
                    - name: prov-app
                      document-types: [PROV_SURAT, PROV_PENGUMUMAN]
                      signers: []
                """);
        r.add("tawqi.provision.file", FILE::toString);
        r.add("tawqi.provision.credentials-file", CREDENTIALS::toString);
    }

    @Autowired
    private DocumentTypeRepository documentTypeRepository;
    @Autowired
    private ApiClientRepository apiClientRepository;
    @Autowired
    private ApiClientService apiClientService;
    @Autowired
    private TransactionTemplate transaction;

    @Test
    void writesTypesClientAndOwnerOnlyCredentials() throws IOException {
        assertThat(documentTypeRepository.findById("PROV_SURAT")).map(DocumentType::getName).contains("Surat Uji");
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(CREDENTIALS))).isEqualTo("rw-------");

        Map<String, String> creds = Files.readAllLines(CREDENTIALS).stream()
                .map(l -> l.split("=", 2)).collect(Collectors.toMap(p -> p[0], p -> p[1]));
        assertThat(creds).containsOnlyKeys("prov-app.api-key", "prov-app.webhook-secret");

        ApiClient client = apiClientService.authenticate(creds.get("prov-app.api-key")).orElseThrow();
        assertThat(client.getName()).isEqualTo("prov-app");
        assertThat(apiClientService.webhookSecret(client)).isEqualTo(creds.get("prov-app.webhook-secret"));
        List<String> types = transaction.execute(s -> apiClientRepository.findById(client.getId()).orElseThrow()
                .getDocumentTypes().stream().map(DocumentType::getCode).sorted().toList());
        assertThat(types).containsExactly("PROV_PENGUMUMAN", "PROV_SURAT");
    }

    @Test
    void refusesExistingEntriesWithoutWritingAnything() {
        Path other = DIR.resolve("again.env");
        ProvisionRunner again = new ProvisionRunner(new ProvisionProperties(FILE.toString(), other.toString()),
                documentTypeRepository, apiClientRepository, apiClientService, transaction);

        assertThatThrownBy(() -> again.run(new DefaultApplicationArguments()))
                .hasMessageContaining("document type exists: PROV_SURAT");
        assertThat(other).doesNotExist();
        assertThat(apiClientRepository.findAll()).filteredOn(c -> c.getName().equals("prov-app")).hasSize(1);
    }

    @Test
    void refusesExistingCredentialsFile() {
        ProvisionRunner again = new ProvisionRunner(
                new ProvisionProperties(FILE.toString(), CREDENTIALS.toString()),
                documentTypeRepository, apiClientRepository, apiClientService, transaction);

        assertThatThrownBy(() -> again.run(new DefaultApplicationArguments()))
                .hasMessageContaining("credentials file exists");
    }
}
