package id.artivisi.tawqi.sandbox;

import id.artivisi.tawqi.config.TawqiProperties;
import id.artivisi.tawqi.domain.ApiClient;
import id.artivisi.tawqi.domain.Document;
import id.artivisi.tawqi.domain.DocumentType;
import id.artivisi.tawqi.domain.PortalAccount;
import id.artivisi.tawqi.domain.PositionHolder;
import id.artivisi.tawqi.domain.SignaturePlacement;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.domain.SignerType;
import id.artivisi.tawqi.repository.DocumentTypeRepository;
import id.artivisi.tawqi.repository.PortalAccountRepository;
import id.artivisi.tawqi.repository.PositionHolderRepository;
import id.artivisi.tawqi.service.AdminApiTokenService;
import id.artivisi.tawqi.service.AdminService;
import id.artivisi.tawqi.service.ApiClientService;
import id.artivisi.tawqi.service.AuditService;
import id.artivisi.tawqi.service.Commands;
import id.artivisi.tawqi.service.PortalAccountService;
import id.artivisi.tawqi.service.SignerService;
import id.artivisi.tawqi.service.SigningService;
import id.artivisi.tawqi.service.StorageService;
import id.artivisi.tawqi.service.Totp;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Loads a sandbox pack ({@code tawqi.sandbox.pack}, a YAML file) on the first start of an
 * installation for development and client integration tests (profile {@code sandbox}; refused
 * together with {@code prod}). Everything goes through the same services as the API and portal,
 * so keys, certificates and signatures are real. Officials and data are invented.
 *
 * <p>First start only: a database with the seed marker is left as it is (a restart of the same
 * stack); a database with data but no marker, or non-empty document storage, is refused.
 *
 * <p>API keys, webhook secrets and admin API tokens are given in the pack, so a client's tests
 * know them. An activated holder with {@code totp-secret} is activated through
 * {@link PortalAccountService#activate} with a code of the previous TOTP step, as if the official
 * had enrolled: consent recorded, certificate issued, and the current step left free for the
 * client's first signature. An activated holder without {@code totp-secret} gets the certificate
 * and enrolls at the first portal login.
 */
@Component
@Profile("sandbox")
@Order(2)
public class SandboxSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SandboxSeeder.class);
    private static final String ACTOR = "sandbox-seed";
    private static final String IP = "127.0.0.1";
    private static final String MARKER_ENTITY = "SandboxPack";
    private static final String MARKER_ACTION = "SEEDED";

    private final SandboxProperties sandbox;
    private final TawqiProperties properties;
    private final Environment environment;
    private final JdbcTemplate jdbc;
    private final DocumentTypeRepository documentTypeRepository;
    private final SignerService signerService;
    private final ApiClientService apiClientService;
    private final SigningService signingService;
    private final PortalAccountRepository portalAccountRepository;
    private final PortalAccountService portalAccountService;
    private final PositionHolderRepository holderRepository;
    private final StorageService storageService;
    private final AdminService adminService;
    private final AdminApiTokenService adminApiTokenService;
    private final AuditService auditService;

    public SandboxSeeder(SandboxProperties sandbox, TawqiProperties properties, Environment environment,
                         JdbcTemplate jdbc, DocumentTypeRepository documentTypeRepository,
                         SignerService signerService, ApiClientService apiClientService,
                         SigningService signingService, PortalAccountRepository portalAccountRepository,
                         PortalAccountService portalAccountService, PositionHolderRepository holderRepository,
                         StorageService storageService, AdminService adminService,
                         AdminApiTokenService adminApiTokenService, AuditService auditService) {
        this.sandbox = sandbox;
        this.properties = properties;
        this.environment = environment;
        this.jdbc = jdbc;
        this.documentTypeRepository = documentTypeRepository;
        this.signerService = signerService;
        this.apiClientService = apiClientService;
        this.signingService = signingService;
        this.portalAccountRepository = portalAccountRepository;
        this.portalAccountService = portalAccountService;
        this.holderRepository = holderRepository;
        this.storageService = storageService;
        this.adminService = adminService;
        this.adminApiTokenService = adminApiTokenService;
        this.auditService = auditService;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (Arrays.asList(environment.getActiveProfiles()).contains("prod")) {
            throw new IllegalStateException("Sandbox refused: profile sandbox is active together with prod");
        }
        Path packFile = Path.of(sandbox.pack());
        if (seeded()) {
            log.info("Sandbox pack already seeded; database left as it is ({})", packFile.toAbsolutePath());
            return;
        }
        requireEmpty();
        SandboxPack pack = load(packFile);

        for (SandboxPack.DocumentTypeSeed t : required(pack.documentTypes(), "document-types")) {
            documentTypeRepository.save(new DocumentType(t.code(), t.name(), ACTOR));
        }
        // Activation covers every pending holding of an account at once: holdings that stay
        // pending are appointed after it.
        Map<UUID, String> toActivate = new LinkedHashMap<>();
        List<Runnable> pendingAppointments = new ArrayList<>();
        for (SandboxPack.SignerSeed s : required(pack.signers(), "signers")) {
            Signer signer = signerService.create(toSigner(s), new HashSet<>(s.documentTypes()), ACTOR);
            if (s.type() == SignerType.PERSONAL) {
                for (SandboxPack.HolderSeed h : required(s.holders(), s.username() + ".holders")) {
                    if (h.activated() == null) {
                        throw new IllegalStateException("Holder " + h.email() + " of " + s.username()
                                + ": 'activated' is required");
                    }
                    if (h.activated()) {
                        seedHolder(signer, h, toActivate);
                    } else {
                        pendingAppointments.add(() -> seedHolder(signer, h, toActivate));
                    }
                }
            } else {
                signerService.issueInstitutionalCertificate(signer, ACTOR);
            }
        }
        toActivate.forEach(this::activate);
        pendingAppointments.forEach(Runnable::run);

        for (String email : required(pack.admins(), "admins")) {
            adminService.grantAdmin(email, ACTOR, IP);
        }
        for (SandboxPack.AdminTokenSeed t : required(pack.adminTokens(), "admin-tokens")) {
            PortalAccount owner = portalAccountRepository.findByEmail(PortalAccount.normalizeEmail(t.email()))
                    .orElseThrow(() -> new IllegalStateException("Admin token for " + t.email() + ": no such account"));
            adminApiTokenService.issueWithValue(owner.getId(), t.label(), properties.portal().adminTokenMaxHours(),
                    t.token(), IP);
        }
        Map<String, ApiClient> clients = new HashMap<>();
        for (SandboxPack.ApiClientSeed c : required(pack.apiClients(), "api-clients")) {
            clients.put(c.name(), apiClientService.createWithCredentials(c.name(), new HashSet<>(c.documentTypes()),
                    new HashSet<>(c.signers()), c.apiKey(), c.webhookSecret(), ACTOR).client());
        }
        for (SandboxPack.DocumentSeed d : required(pack.documents(), "documents")) {
            ApiClient client = clients.get(d.client());
            if (client == null) {
                throw new IllegalStateException("Document " + d.externalReference() + " names unknown client " + d.client());
            }
            Document doc = d.institutionalKey() != null ? signNow(d, client) : submitAndDrive(d, client);
            log.info("Sandbox document {} {} {}", doc.getDocumentCode(), doc.getStatus(), d.externalReference());
        }
        auditService.log(MARKER_ENTITY, UUID.randomUUID(), MARKER_ACTION, ACTOR,
                Map.of("pack", packFile.toAbsolutePath().toString()), IP);
        log.info("Sandbox pack {} loaded: {} document types, {} signers, {} API clients, {} admin tokens, "
                        + "{} documents", packFile.toAbsolutePath(), pack.documentTypes().size(), pack.signers().size(),
                pack.apiClients().size(), pack.adminTokens().size(), pack.documents().size());
    }

    private boolean seeded() {
        Integer markers = jdbc.queryForObject("SELECT count(*) FROM audit_entries WHERE entity_type = ? AND action = ?",
                Integer.class, MARKER_ENTITY, MARKER_ACTION);
        return markers != null && markers > 0;
    }

    private void requireEmpty() {
        if (documentTypeRepository.count() > 0) {
            throw new IllegalStateException("Sandbox refused: the database has data but no sandbox seed marker. "
                    + "Seed only an empty installation (docker compose down -v).");
        }
        Path storage = Path.of(properties.storage().path());
        if (Files.isDirectory(storage)) {
            try (var entries = Files.list(storage)) {
                if (entries.findAny().isPresent()) {
                    throw new IllegalStateException("Sandbox refused: document storage is not empty: "
                            + storage.toAbsolutePath() + ". Seed only an empty installation.");
                }
            } catch (IOException e) {
                throw new UncheckedIOException("Failed to read document storage " + storage, e);
            }
        }
    }

    /** Enrolls the pack's TOTP secret and activates every pending holding of the account. */
    private void activate(UUID accountId, String totpSecret) {
        long previousStep = Totp.step(Instant.now()) - 1;
        var result = portalAccountService.activate(accountId, totpSecret, Totp.code(totpSecret, previousStep),
                true, IP);
        if (result != PortalAccountService.ActivationResult.ACTIVATED) {
            throw new IllegalStateException("Activation of account " + accountId + " failed: " + result
                    + " (is totp-secret base32?)");
        }
    }

    private Document signNow(SandboxPack.DocumentSeed d, ApiClient client) {
        byte[] pdf = SandboxLetterRenderer.render(properties.institution().name(), d);
        var cmd = new Commands.SignNow(d.externalReference(), d.documentType(), d.title(), subject(d),
                d.issueDate(), d.institutionalKey(),
                new Commands.RequestedBy(d.requestedBy().user(), d.requestedBy().unit()),
                SandboxLetterRenderer.BOX_1, d.externalReference() + ".pdf", pdf);
        Document doc = signingService.signNow(cmd, client, IP).document();
        if (d.outcome() == SandboxPack.Outcome.REVOKED) {
            return signingService.revoke(doc.getId(), d.reason(), client.getName(), IP);
        }
        return doc;
    }

    private Document submitAndDrive(SandboxPack.DocumentSeed d, ApiClient client) {
        List<SignaturePlacement> boxes = List.of(SandboxLetterRenderer.BOX_1, SandboxLetterRenderer.BOX_2);
        if (d.signers().size() > boxes.size()) {
            throw new IllegalStateException(d.externalReference() + ": demo letters reserve " + boxes.size() + " boxes");
        }
        List<Commands.SignerAssignment> assignments = new ArrayList<>();
        for (int i = 0; i < d.signers().size(); i++) {
            assignments.add(new Commands.SignerAssignment(d.signers().get(i), boxes.get(i), null));
        }
        byte[] pdf = SandboxLetterRenderer.render(properties.institution().name(), d);
        // Without callbackUrl no webhook is sent; a seed sets one only to show failed deliveries.
        var cmd = new Commands.Submit(d.externalReference(), d.documentType(), d.title(), subject(d), d.issueDate(),
                assignments, d.workflow(), d.callbackUrl(), d.externalReference() + ".pdf", pdf);
        Document doc = signingService.submit(cmd, client, client.getName(), IP).document();

        return switch (d.outcome()) {
            case PENDING -> doc;
            case PARTIALLY_SIGNED -> signingService.sign(doc.getId(), d.signers().getFirst(), SigningService.READ_STATEMENT, IP);
            case SIGNED -> signAll(doc, d);
            case REJECTED -> signingService.reject(doc.getId(), d.signers().getFirst(), d.reason(), IP);
            case REVOKED -> signingService.revoke(signAll(doc, d).getId(), d.reason(), client.getName(), IP);
        };
    }

    private Document signAll(Document doc, SandboxPack.DocumentSeed d) {
        Document current = doc;
        for (String signer : d.signers()) {
            current = signingService.sign(doc.getId(), signer, SigningService.READ_STATEMENT, IP);
        }
        return current;
    }

    private static Commands.Subject subject(SandboxPack.DocumentSeed d) {
        return new Commands.Subject(d.subject().name(), d.subject().identifier(), d.subject().identifierLabel());
    }

    private Signer toSigner(SandboxPack.SignerSeed s) {
        if (s.type() == SignerType.PERSONAL) {
            return Signer.personal(s.username(), s.position(), ACTOR);
        }
        return Signer.institutional(s.username(), s.displayName(), s.unitName(), s.authorisingSkNumber(),
                s.authorisingSkDate(), s.accountablePosition(), ACTOR);
    }

    /**
     * Officials hold their position under a stand-in SK. An activated holding with a TOTP secret
     * is activated after all such holdings of the account are appointed; one without gets its
     * certificate now. An ended holding is ended through the admin service, as an admin would.
     */
    private void seedHolder(Signer position, SandboxPack.HolderSeed h, Map<UUID, String> toActivate) {
        if (h.totpSecret() != null && !h.activated()) {
            throw new IllegalStateException("Holder " + h.email() + " of " + position.getUsername()
                    + ": totp-secret is for an activated holder");
        }
        PortalAccount account = portalAccountRepository.findByEmail(PortalAccount.normalizeEmail(h.email()))
                .orElseGet(() -> portalAccountRepository.save(PortalAccount.create(h.email(), ACTOR)));
        byte[] sk = SandboxLetterRenderer.renderAppointmentSk(properties.institution().name(), position.getPosition(), h);
        String sha256 = Commands.sha256Hex(sk);
        PositionHolder holder = holderRepository.save(PositionHolder.appoint(position, account, h.displayName(),
                h.nip(), h.nidn(), h.appointmentSkNumber(), h.appointmentSkDate(), sha256,
                storageService.storeAppointmentSk(sha256, sk), h.termStart(), h.termEnd(), false, ACTOR));
        if (h.activated() && h.totpSecret() != null) {
            String previous = toActivate.putIfAbsent(account.getId(), h.totpSecret());
            if (previous != null && !previous.equals(h.totpSecret())) {
                throw new IllegalStateException("Holder " + h.email() + ": holdings of one account give different "
                        + "totp-secret values");
            }
        } else if (h.activated()) {
            signerService.issueHolderCertificate(holder, ACTOR);
        }
        if (h.endedReason() != null) {
            adminService.endHolder(holder.getId(), h.endedReason(), ACTOR, IP);
        }
    }

    private static <T> List<T> required(List<T> list, String name) {
        if (list == null) {
            throw new IllegalStateException("Sandbox pack: '" + name + "' is required (an empty list is allowed)");
        }
        return list;
    }

    static SandboxPack load(Path file) {
        FileSystemResource resource = new FileSystemResource(file);
        if (!resource.exists()) {
            throw new IllegalStateException("Sandbox pack not found: " + file.toAbsolutePath());
        }
        try {
            List<PropertySource<?>> sources = new YamlPropertySourceLoader().load("sandbox-pack", resource);
            return new Binder(ConfigurationPropertySources.from(sources))
                    .bind("seed", SandboxPack.class)
                    .orElseThrow(() -> new IllegalStateException("Sandbox pack " + file + " has no 'seed' root"));
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read sandbox pack " + file, e);
        }
    }
}
