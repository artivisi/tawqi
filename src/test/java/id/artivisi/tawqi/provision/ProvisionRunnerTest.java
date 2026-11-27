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
                  personal-signers:
                    - username: prov-waket1
                      display-name: Dr. Uji Coba, M.T.
                      email: Prov.Waket1@Test.Local
                      position: Wakil Ketua I
                      appointment-sk-number: 003/SK/2024
                      appointment-sk-date: 2024-02-19
                      term-start: 2024-02-19
                      term-end: 2099-08-31
                      document-types: [PROV_SURAT]
                      api-clients: [prov-app]
                      identity-check:
                        checked-at: 2026-11-27T03:00:00Z
                        checked-by: Admin Uji
                        documents: KTP, SK 003/SK/2024
                    - username: prov-kaprodi
                      display-name: Dr. Uji Coba, M.T.
                      email: prov.waket1@test.local
                      position: Ketua Program Studi
                      appointment-sk-number: 010/SK/2024
                      appointment-sk-date: 2024-02-19
                      term-start: 2024-02-19
                      term-end: 2099-08-31
                      document-types: [PROV_PENGUMUMAN]
                      api-clients: []
                  portal-return-urls:
                    - client: prov-app
                      url: https://prov-app.test.local/
                  api-client-scopes:
                    - client: prov-app
                      document-types: [PROV_SURAT]
                  totp-resets: []
                  admins: [prov.waket1@test.local, prov.admin@test.local]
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
    private TransactionTemplate transaction;

    /** admins: an official's existing account gets the role; a person without a position gets an account. */
    @Test
    void grantsAdmins() {
        assertThat(portalAccountRepository.findByEmail("prov.waket1@test.local").orElseThrow().isAdmin()).isTrue();
        PortalAccount adminOnly = portalAccountRepository.findByEmail("prov.admin@test.local").orElseThrow();
        assertThat(adminOnly.isAdmin()).isTrue();
        assertThat(adminOnly.getAdminGrantedBy()).isEqualTo("provision");
        Integer positions = transaction.execute(s -> portalAccountRepository.findById(adminOnly.getId())
                .orElseThrow().getSigners().size());
        assertThat(positions).isZero();
    }

    @Test
    void registersPositionsOfOnePersonUnderOneAccount() {
        PortalAccount account = portalAccountRepository.findByEmail("prov.waket1@test.local").orElseThrow();
        assertThat(account.isIdentityChecked()).isTrue();
        assertThat(account.getIdentityCheckedBy()).isEqualTo("Admin Uji");
        assertThat(account.isTotpEnrolled()).isFalse();

        transaction.executeWithoutResult(s -> {
            Signer waket = signerRepository.findByUsernameAndDeletedAtIsNull("prov-waket1").orElseThrow();
            Signer kaprodi = signerRepository.findByUsernameAndDeletedAtIsNull("prov-kaprodi").orElseThrow();
            assertThat(waket.getPortalAccount().getId()).isEqualTo(account.getId());
            assertThat(kaprodi.getPortalAccount().getId()).isEqualTo(account.getId());
            ApiClient client = apiClientRepository.findByName("prov-app").orElseThrow();
            assertThat(client.getSigners()).extracting(Signer::getUsername).containsExactly("prov-waket1");
            assertThat(client.getPortalReturnUrl()).isEqualTo("https://prov-app.test.local/");
        });
        // Not activated: two positions waiting, no certificate yet.
        assertThat(portalAccountService.activationState(account.getId()).pending()).hasSize(2);
        assertThat(mailMessageRepository.findByRecipientOrderByCreatedAtAsc("prov.waket1@test.local"))
                .extracting(MailMessage::getKind)
                .containsExactly(MailMessage.Kind.ACTIVATION_INVITE, MailMessage.Kind.ACTIVATION_INVITE);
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
                portalAccountService, adminService, transaction);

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
                portalAccountService, adminService, transaction);

        assertThatThrownBy(() -> again.run(new DefaultApplicationArguments()))
                .hasMessageContaining("credentials file exists");
    }
}
