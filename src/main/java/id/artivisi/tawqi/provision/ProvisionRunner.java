package id.artivisi.tawqi.provision;

import id.artivisi.tawqi.domain.DocumentType;
import id.artivisi.tawqi.repository.ApiClientRepository;
import id.artivisi.tawqi.repository.DocumentTypeRepository;
import id.artivisi.tawqi.repository.SignerRepository;
import id.artivisi.tawqi.service.AdminService;
import id.artivisi.tawqi.service.ApiClientService;
import id.artivisi.tawqi.service.PortalAccountService;
import id.artivisi.tawqi.service.PositionService;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Arrays;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Loads document types, API clients, positions and admins into an installation, for the
 * first admin and for repeatable setups
 * (profile {@code provision}, run once next to the service with its environment and
 * {@code spring.main.web-application-type=none}). All entries are written in one transaction,
 * the credentials file last, so a failure leaves neither rows nor a file. Keys and secrets are
 * never logged.
 */
@Component
@Profile("provision")
public class ProvisionRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ProvisionRunner.class);
    private static final String ACTOR = "provision";

    private final ProvisionProperties properties;
    private final DocumentTypeRepository documentTypeRepository;
    private final ApiClientRepository apiClientRepository;
    private final ApiClientService apiClientService;
    private final SignerRepository signerRepository;
    private final PortalAccountService portalAccountService;
    private final AdminService adminService;
    private final PositionService positionService;
    private final TransactionTemplate transaction;

    public ProvisionRunner(ProvisionProperties properties, DocumentTypeRepository documentTypeRepository,
                           ApiClientRepository apiClientRepository, ApiClientService apiClientService,
                           SignerRepository signerRepository, PortalAccountService portalAccountService,
                           AdminService adminService, PositionService positionService,
                           TransactionTemplate transaction) {
        this.adminService = adminService;
        this.positionService = positionService;
        this.signerRepository = signerRepository;
        this.portalAccountService = portalAccountService;
        this.properties = properties;
        this.documentTypeRepository = documentTypeRepository;
        this.apiClientRepository = apiClientRepository;
        this.apiClientService = apiClientService;
        this.transaction = transaction;
    }

    @Override
    public void run(ApplicationArguments args) {
        ProvisionFile file = load(Path.of(properties.file()));
        Path credentials = Path.of(properties.credentialsFile());
        if (Files.exists(credentials)) {
            throw new IllegalStateException("Provision refused: credentials file exists: " + credentials);
        }
        int[] grantTypes = new int[1];
        int[] grantClients = new int[1];
        int[] grantUnchanged = new int[1];
        transaction.executeWithoutResult(status -> {
            for (ProvisionFile.DocumentTypeEntry t : file.documentTypes()) {
                if (documentTypeRepository.existsById(t.code())) {
                    throw new IllegalStateException("Provision refused: document type exists: " + t.code());
                }
                documentTypeRepository.save(new DocumentType(t.code(), t.name(), ACTOR));
            }
            List<String> lines = new ArrayList<>();
            for (ProvisionFile.ApiClientEntry c : file.apiClients()) {
                if (apiClientRepository.existsByName(c.name())) {
                    throw new IllegalStateException("Provision refused: API client exists: " + c.name());
                }
                var issued = apiClientService.create(c.name(), new HashSet<>(c.documentTypes()),
                        new HashSet<>(c.signers()), ACTOR);
                if (c.holderAdmin()) {
                    apiClientService.grantHolderAdmin(c.name(), ACTOR);
                }
                lines.add(c.name() + ".api-key=" + issued.apiKey());
                lines.add(c.name() + ".webhook-secret=" + issued.webhookSecret());
            }
            for (ProvisionFile.PositionEntry p : file.positions()) {
                positionService.createPosition(new PositionService.NewPosition(p.code(), p.title(),
                        new HashSet<>(p.documentTypes()), new HashSet<>(p.apiClients())), ACTOR, null);
            }
            for (ProvisionFile.PositionGrantEntry g : file.positionGrants()) {
                var result = positionService.grantAccess(g.position(), new HashSet<>(g.documentTypes()),
                        new HashSet<>(g.apiClients()), ACTOR, null);
                grantTypes[0] += result.typesAdded();
                grantClients[0] += result.clientsAdded();
                grantUnchanged[0] += result.unchanged();
            }
            for (ProvisionFile.PortalReturnUrlEntry r : file.portalReturnUrls()) {
                apiClientRepository.findByName(r.client())
                        .orElseThrow(() -> new IllegalStateException("Provision refused: unknown API client: "
                                + r.client()))
                        .setPortalReturnUrl(r.url(), ACTOR);
            }
            for (ProvisionFile.ApiClientScopeEntry c : file.apiClientScopes()) {
                apiClientService.replaceDocumentTypes(c.client(), new HashSet<>(c.documentTypes()), ACTOR);
            }
            for (String email : file.totpResets()) {
                portalAccountService.resetTotp(email, ACTOR);
            }
            for (String email : file.admins()) {
                adminService.grantAdmin(email, ACTOR, null);
            }
            if (!lines.isEmpty()) {
                writeCredentials(credentials, lines);
            }
        });
        log.info("Provisioned {} document types, {} API clients, {} positions, {} position grants "
                        + "({} document types added, {} client grants added, {} already granted), {} return URLs, "
                        + "{} client scopes, {} TOTP resets, {} admins{}",
                file.documentTypes().size(), file.apiClients().size(), file.positions().size(),
                file.positionGrants().size(), grantTypes[0], grantClients[0], grantUnchanged[0],
                file.portalReturnUrls().size(), file.apiClientScopes().size(), file.totpResets().size(),
                file.admins().size(),
                file.apiClients().isEmpty() ? "" : "; credentials written to " + credentials.toAbsolutePath());
    }

    static ProvisionFile load(Path path) {
        FileSystemResource resource = new FileSystemResource(path);
        if (!resource.exists()) {
            throw new IllegalStateException("Provision file not found: " + path);
        }
        try {
            List<PropertySource<?>> sources = new YamlPropertySourceLoader().load("provision", resource);
            for (PropertySource<?> source : sources) {
                if (source instanceof EnumerablePropertySource<?> e && Arrays.stream(e.getPropertyNames())
                        .anyMatch(n -> n.startsWith("provision.personal-signers"))) {
                    throw new IllegalStateException("Provision file " + path + ": personal-signers is no longer "
                            + "supported; list positions, and appoint holders on the admin pages with the SK PDF");
                }
            }
            ProvisionFile file = new Binder(ConfigurationPropertySources.from(sources))
                    .bind("provision", ProvisionFile.class)
                    .orElseThrow(() -> new IllegalStateException("Provision file " + path + " has no 'provision' root"));
            if (file.documentTypes() == null || file.apiClients() == null || file.positions() == null
                    || file.positionGrants() == null || file.portalReturnUrls() == null || file.apiClientScopes() == null
                    || file.totpResets() == null || file.admins() == null) {
                throw new IllegalStateException("Provision file " + path + " must list document-types, api-clients, "
                        + "positions, position-grants, portal-return-urls, api-client-scopes, totp-resets and admins "
                        + "(an empty list is allowed)");
            }
            for (ProvisionFile.ApiClientScopeEntry c : file.apiClientScopes()) {
                if (c.client() == null || c.documentTypes() == null || c.documentTypes().isEmpty()) {
                    throw new IllegalStateException("Provision file " + path
                            + ": api-client-scopes entries need client and at least one document type");
                }
            }
            for (ProvisionFile.PositionEntry p : file.positions()) {
                if (p.code() == null || p.title() == null || p.documentTypes() == null || p.apiClients() == null) {
                    throw new IllegalStateException("Provision file " + path + ": position " + p.code()
                            + " needs code, title, document-types and api-clients");
                }
            }
            for (ProvisionFile.PositionGrantEntry g : file.positionGrants()) {
                if (g.position() == null || g.documentTypes() == null || g.apiClients() == null
                        || g.documentTypes().isEmpty() && g.apiClients().isEmpty()) {
                    throw new IllegalStateException("Provision file " + path + ": position-grants entries need "
                            + "position, document-types and api-clients (a list may be empty, not both)");
                }
            }
            for (ProvisionFile.PortalReturnUrlEntry r : file.portalReturnUrls()) {
                if (r.client() == null || r.url() == null || !r.url().matches("https?://[^/?#]+/.*")) {
                    throw new IllegalStateException("Provision file " + path
                            + ": portal-return-urls entries need client and an absolute http(s) url");
                }
            }
            for (ProvisionFile.ApiClientEntry c : file.apiClients()) {
                if (c.name() == null || c.documentTypes() == null || c.signers() == null
                        || c.holderAdmin() == null) {
                    throw new IllegalStateException("Provision file " + path
                            + ": every API client needs name, document-types, signers and holder-admin");
                }
            }
            return file;
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read provision file " + path, e);
        }
    }

    private static void writeCredentials(Path file, List<String> lines) {
        try {
            Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            Files.write(file, lines, StandardCharsets.UTF_8, StandardOpenOption.TRUNCATE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to write credentials to " + file, e);
        }
    }
}
