package id.artivisi.tawqi.provision;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.artivisi.tawqi.TawqiTestConfig;
import id.artivisi.tawqi.domain.ApiClient;
import id.artivisi.tawqi.domain.DocumentType;
import id.artivisi.tawqi.domain.MailMessage;
import id.artivisi.tawqi.domain.PortalAccount;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.repository.ApiClientRepository;
import id.artivisi.tawqi.repository.DocumentTypeRepository;
import id.artivisi.tawqi.repository.MailMessageRepository;
import id.artivisi.tawqi.repository.PortalAccountRepository;
import id.artivisi.tawqi.repository.SignerRepository;
import id.artivisi.tawqi.service.AdminService;
import id.artivisi.tawqi.service.ApiClientService;
import id.artivisi.tawqi.service.PortalAccountService;
import id.artivisi.tawqi.service.PositionService;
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

/**
 * The provision profile loads document types, an API client and personal signers, and writes
 * usable credentials once.
 */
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
                      holder-admin: false
                  positions:
                    - code: prov-waket1
                      title: Wakil Ketua I
                      document-types: [PROV_SURAT]
                      api-clients: [prov-app]
                    - code: prov-kaprodi
                      title: Ketua Program Studi
                      document-types: [PROV_PENGUMUMAN]
                      api-clients: []
                  position-grants: []
                  portal-return-urls:
                    - client: prov-app
                      url: https://prov-app.test.local/
                  api-client-scopes:
                    - client: prov-app
                      document-types: [PROV_SURAT]
                  totp-resets: []
                  admins: [prov.admin@test.local]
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
    private SignerRepository signerRepository;
    @Autowired
    private PortalAccountService portalAccountService;
    @Autowired
    private PortalAccountRepository portalAccountRepository;
    @Autowired
    private MailMessageRepository mailMessageRepository;
    @Autowired
    private AdminService adminService;
    @Autowired
    private PositionService positionService;
    @Autowired
    private TransactionTemplate transaction;

    /** admins: a person without a position gets an account with the admin role. */
    @Test
    void grantsAdmins() {
        PortalAccount adminOnly = portalAccountRepository.findByEmail("prov.admin@test.local").orElseThrow();
        assertThat(adminOnly.isAdmin()).isTrue();
        assertThat(adminOnly.getAdminGrantedBy()).isEqualTo("provision");
        Integer holdings = transaction.execute(s -> portalAccountRepository.findById(adminOnly.getId())
                .orElseThrow().getHoldings().size());
        assertThat(holdings).isZero();
    }

    /** positions: created without holders; holders are appointed on the admin page with the SK. */
    @Test
    void createsPositionsWithoutHolders() {
        transaction.executeWithoutResult(s -> {
            Signer waket = signerRepository.findByUsernameAndDeletedAtIsNull("prov-waket1").orElseThrow();
            Signer kaprodi = signerRepository.findByUsernameAndDeletedAtIsNull("prov-kaprodi").orElseThrow();
            assertThat(waket.getPosition()).isEqualTo("Wakil Ketua I");
            assertThat(waket.getHolders()).isEmpty();
            assertThat(kaprodi.getAllowedDocumentTypes()).extracting(DocumentType::getCode)
                    .containsExactly("PROV_PENGUMUMAN");
            ApiClient client = apiClientRepository.findByName("prov-app").orElseThrow();
            assertThat(client.getSigners()).extracting(Signer::getUsername).containsExactly("prov-waket1");
            assertThat(client.getPortalReturnUrl()).isEqualTo("https://prov-app.test.local/");
        });
        assertThat(mailMessageRepository.findAll()).extracting(MailMessage::getKind)
                .doesNotContain(MailMessage.Kind.ACTIVATION_INVITE);
    }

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
        // api-client-scopes runs after the client is created and narrows it.
        assertThat(types).containsExactly("PROV_SURAT");
    }

    @Test
    void refusesExistingEntriesWithoutWritingAnything() {
        Path other = DIR.resolve("again.env");
        ProvisionRunner again = new ProvisionRunner(new ProvisionProperties(FILE.toString(), other.toString()),
                documentTypeRepository, apiClientRepository, apiClientService, signerRepository,
                portalAccountService, adminService, positionService, transaction);

        assertThatThrownBy(() -> again.run(new DefaultApplicationArguments()))
                .hasMessageContaining("document type exists: PROV_SURAT");
        assertThat(other).doesNotExist();
        assertThat(apiClientRepository.findAll()).filteredOn(c -> c.getName().equals("prov-app")).hasSize(1);
    }

    @Test
    void refusesExistingCredentialsFile() {
        ProvisionRunner again = new ProvisionRunner(
                new ProvisionProperties(FILE.toString(), CREDENTIALS.toString()),
                documentTypeRepository, apiClientRepository, apiClientService, signerRepository,
                portalAccountService, adminService, positionService, transaction);

        assertThatThrownBy(() -> again.run(new DefaultApplicationArguments()))
                .hasMessageContaining("credentials file exists");
    }

    /** position-grants: adds types and client access to existing positions, never removes, reports repeats. */
    @Test
    void grantsAccessToExistingPositionsAndRefusesUnknownOnes() throws IOException {
        Path grants = DIR.resolve("grants.yml");
        Files.writeString(grants, """
                provision:
                  document-types:
                    - code: PROV_NOTULEN
                      name: Notulen Uji
                  api-clients: []
                  positions: []
                  position-grants:
                    - position: prov-kaprodi
                      document-types: [PROV_NOTULEN, PROV_PENGUMUMAN]
                      api-clients: [prov-app]
                  portal-return-urls: []
                  api-client-scopes: []
                  totp-resets: []
                  admins: []
                """);
        runner(grants).run(new DefaultApplicationArguments());

        transaction.executeWithoutResult(s -> {
            Signer kaprodi = signerRepository.findByUsernameAndDeletedAtIsNull("prov-kaprodi").orElseThrow();
            assertThat(kaprodi.getAllowedDocumentTypes()).extracting(DocumentType::getCode)
                    .containsExactlyInAnyOrder("PROV_PENGUMUMAN", "PROV_NOTULEN");
            assertThat(apiClientRepository.findByName("prov-app").orElseThrow().getSigners())
                    .extracting(Signer::getUsername).containsExactlyInAnyOrder("prov-waket1", "prov-kaprodi");
        });

        PositionService.GrantResult again = transaction.execute(s -> positionService.grantAccess("prov-kaprodi",
                java.util.Set.of("PROV_NOTULEN"), java.util.Set.of("prov-app"), "provision", null));
        assertThat(again).isEqualTo(new PositionService.GrantResult(0, 0, 2));

        Path unknown = DIR.resolve("unknown.yml");
        Files.writeString(unknown, Files.readString(grants)
                .replace("name: Notulen Uji", "name: Notulen Dua").replace("PROV_NOTULEN", "PROV_NOTULEN2")
                .replace("prov-kaprodi", "prov-tidak-ada"));
        assertThatThrownBy(() -> runner(unknown).run(new DefaultApplicationArguments()))
                .hasMessageContaining("Unknown position: prov-tidak-ada");
        assertThat(documentTypeRepository.findById("PROV_NOTULEN2")).isEmpty();
    }

    private ProvisionRunner runner(Path file) {
        return new ProvisionRunner(new ProvisionProperties(file.toString(), DIR.resolve(file.getFileName() + ".env")
                .toString()), documentTypeRepository, apiClientRepository, apiClientService, signerRepository,
                portalAccountService, adminService, positionService, transaction);
    }
}
