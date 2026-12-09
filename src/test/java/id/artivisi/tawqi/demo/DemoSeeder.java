package id.artivisi.tawqi.demo;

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
import id.artivisi.tawqi.service.AdminService;
import id.artivisi.tawqi.service.ApiClientService;
import id.artivisi.tawqi.service.Commands;
import id.artivisi.tawqi.service.SignerService;
import id.artivisi.tawqi.service.SigningService;
import id.artivisi.tawqi.service.StorageService;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.stereotype.Component;

/**
 * Loads a demo seed pack into an empty installation (profile {@code demo}). Everything goes
 * through the same services as the API and portal, so keys, certificates and signatures are real.
 * Refuses a database that already has document types. API keys and webhook secrets are written
 * once to {@code tawqi.demo.credentials-file} and never logged.
 *
 * Test sources only, so the production jar carries neither the seeder nor the packs. test-run puts
 * the test classes on the classpath; {@code TawqiTestConfig} and {@code Fixtures} are
 * {@code @Profile("test")}, so they stay out of this run. The main class is named because the test
 * sources have their own (UserManualGenerator).
 *
 * <pre>./mvnw spring-boot:test-run -Dspring-boot.run.main-class=id.artivisi.tawqi.TawqiApplication \
 *   -Dspring-boot.run.profiles=dev,demo \
 *   -Dspring-boot.run.arguments="--tawqi.demo.pack=stmik --tawqi.demo.credentials-file=data/demo-credentials.txt"</pre>
 */
@Component
@Profile("demo")
public class DemoSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoSeeder.class);
    private static final String ACTOR = "demo-seed";
    private static final String IP = "127.0.0.1";

    private final DemoProperties demo;
    private final TawqiProperties properties;
    private final DocumentTypeRepository documentTypeRepository;
    private final SignerService signerService;
    private final ApiClientService apiClientService;
    private final SigningService signingService;
    private final PortalAccountRepository portalAccountRepository;
    private final PositionHolderRepository holderRepository;
    private final StorageService storageService;
    private final AdminService adminService;

    public DemoSeeder(DemoProperties demo, TawqiProperties properties, DocumentTypeRepository documentTypeRepository,
                      SignerService signerService, ApiClientService apiClientService,
                      SigningService signingService, PortalAccountRepository portalAccountRepository,
                      PositionHolderRepository holderRepository, StorageService storageService,
                      AdminService adminService) {
        this.adminService = adminService;
        this.portalAccountRepository = portalAccountRepository;
        this.holderRepository = holderRepository;
        this.storageService = storageService;
        this.demo = demo;
        this.properties = properties;
        this.documentTypeRepository = documentTypeRepository;
        this.signerService = signerService;
        this.apiClientService = apiClientService;
        this.signingService = signingService;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (documentTypeRepository.count() > 0) {
            throw new IllegalStateException("Demo seed refused: the database already has document types. "
                    + "Seed only an empty installation.");
        }
        Path storage = Path.of(properties.storage().path());
        if (Files.isDirectory(storage)) {
            try (var entries = Files.list(storage)) {
                if (entries.findAny().isPresent()) {
                    throw new IllegalStateException("Demo seed refused: document storage is not empty: "
                            + storage.toAbsolutePath() + ". Seed only an empty installation (empty it with the database).");
                }
            } catch (IOException e) {
                throw new UncheckedIOException("Failed to read document storage " + storage, e);
            }
        }
        DemoSeed seed = load(demo.pack());
        Path credentials = Path.of(demo.credentialsFile());
        if (Files.exists(credentials)) {
            throw new IllegalStateException("Demo seed refused: credentials file exists: " + credentials);
        }

        for (DemoSeed.DocumentTypeSeed t : seed.documentTypes()) {
            documentTypeRepository.save(new DocumentType(t.code(), t.name(), ACTOR));
        }
        for (DemoSeed.SignerSeed s : seed.signers()) {
            Signer signer = signerService.create(toSigner(s), new HashSet<>(s.documentTypes()), ACTOR);
            if (s.type() == SignerType.PERSONAL) {
                for (DemoSeed.HolderSeed h : required(s.holders(), s.username() + ".holders")) {
                    seedHolder(signer, h);
                }
            } else {
                signerService.issueInstitutionalCertificate(signer, ACTOR);
            }
        }
        for (String email : required(seed.admins(), "admins")) {
            adminService.grantAdmin(email, ACTOR, IP);
        }
        Map<String, ApiClient> clients = new HashMap<>();
        List<String> credentialLines = new ArrayList<>();
        for (DemoSeed.ApiClientSeed c : seed.apiClients()) {
            var issued = apiClientService.create(c.name(), new HashSet<>(c.documentTypes()),
                    new HashSet<>(c.signers()), ACTOR);
            clients.put(c.name(), issued.client());
            credentialLines.add(c.name() + ".api-key=" + issued.apiKey());
            credentialLines.add(c.name() + ".webhook-secret=" + issued.webhookSecret());
        }
        for (DemoSeed.DocumentSeed d : seed.documents()) {
            ApiClient client = clients.get(d.client());
            if (client == null) {
                throw new IllegalStateException("Document " + d.externalReference() + " names unknown client " + d.client());
            }
            Document doc = d.institutionalKey() != null ? signNow(d, client) : submitAndDrive(d, client);
            log.info("Demo document {} {} {}", doc.getDocumentCode(), doc.getStatus(), d.externalReference());
        }
        writeCredentials(credentials, credentialLines);
        log.info("Demo seed '{}' loaded: {} document types, {} signers, {} API clients, {} documents. "
                        + "Credentials written to {}", demo.pack(), seed.documentTypes().size(), seed.signers().size(),
                seed.apiClients().size(), seed.documents().size(), credentials.toAbsolutePath());
    }

    private Document signNow(DemoSeed.DocumentSeed d, ApiClient client) {
        byte[] pdf = DemoLetterRenderer.render(properties.institution().name(), d);
        var cmd = new Commands.SignNow(d.externalReference(), d.documentType(), d.title(), subject(d),
                d.issueDate(), d.institutionalKey(),
                new Commands.RequestedBy(d.requestedBy().user(), d.requestedBy().unit()),
                DemoLetterRenderer.BOX_1, d.externalReference() + ".pdf", pdf);
        Document doc = signingService.signNow(cmd, client, IP).document();
        if (d.outcome() == DemoSeed.Outcome.REVOKED) {
            return signingService.revoke(doc.getId(), d.reason(), client.getName(), IP);
        }
        return doc;
    }

    private Document submitAndDrive(DemoSeed.DocumentSeed d, ApiClient client) {
        List<SignaturePlacement> boxes = List.of(DemoLetterRenderer.BOX_1, DemoLetterRenderer.BOX_2);
        if (d.signers().size() > boxes.size()) {
            throw new IllegalStateException(d.externalReference() + ": demo letters reserve " + boxes.size() + " boxes");
        }
        List<Commands.SignerAssignment> assignments = new ArrayList<>();
        for (int i = 0; i < d.signers().size(); i++) {
            assignments.add(new Commands.SignerAssignment(d.signers().get(i), boxes.get(i)));
        }
        byte[] pdf = DemoLetterRenderer.render(properties.institution().name(), d);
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

    private Document signAll(Document doc, DemoSeed.DocumentSeed d) {
        Document current = doc;
        for (String signer : d.signers()) {
            current = signingService.sign(doc.getId(), signer, SigningService.READ_STATEMENT, IP);
        }
        return current;
    }

    private static Commands.Subject subject(DemoSeed.DocumentSeed d) {
        return new Commands.Subject(d.subject().name(), d.subject().identifier(), d.subject().identifierLabel());
    }

    private Signer toSigner(DemoSeed.SignerSeed s) {
        if (s.type() == SignerType.PERSONAL) {
            return Signer.personal(s.username(), s.position(), ACTOR);
        }
        return Signer.institutional(s.username(), s.displayName(), s.unitName(), s.authorisingSkNumber(),
                s.authorisingSkDate(), s.accountablePosition(), ACTOR);
    }

    /**
     * Demo officials hold their position under a stand-in SK. An activated holding gets its
     * certificate now and the official enrolls TOTP at the first portal login; an ended holding
     * is ended through the admin service, as an admin would.
     */
    private void seedHolder(Signer position, DemoSeed.HolderSeed h) {
        if (h.activated() == null) {
            throw new IllegalStateException("Holder " + h.email() + " of " + position.getUsername()
                    + ": 'activated' is required");
        }
        PortalAccount account = portalAccountRepository.findByEmail(PortalAccount.normalizeEmail(h.email()))
                .orElseGet(() -> portalAccountRepository.save(PortalAccount.create(h.email(), ACTOR)));
        byte[] sk = DemoLetterRenderer.renderAppointmentSk(properties.institution().name(), position.getPosition(), h);
        String sha256 = Commands.sha256Hex(sk);
        PositionHolder holder = holderRepository.save(PositionHolder.appoint(position, account, h.displayName(),
                h.nip(), h.nidn(), h.appointmentSkNumber(), h.appointmentSkDate(), sha256,
                storageService.storeAppointmentSk(sha256, sk), h.termStart(), h.termEnd(), ACTOR));
        if (h.activated()) {
            signerService.issueHolderCertificate(holder, ACTOR);
        }
        if (h.endedReason() != null) {
            adminService.endHolder(holder.getId(), h.endedReason(), ACTOR, IP);
        }
    }

    private static <T> List<T> required(List<T> list, String name) {
        if (list == null) {
            throw new IllegalStateException("Seed pack: '" + name + "' is required (an empty list is allowed)");
        }
        return list;
    }

    static DemoSeed load(String pack) {
        ClassPathResource resource = new ClassPathResource("demo/" + pack + "/seed.yml");
        if (!resource.exists()) {
            throw new IllegalStateException("Demo seed pack not found: classpath:demo/" + pack + "/seed.yml");
        }
        try {
            List<PropertySource<?>> sources = new YamlPropertySourceLoader().load("demo-seed", resource);
            return new Binder(ConfigurationPropertySources.from(sources))
                    .bind("seed", DemoSeed.class)
                    .orElseThrow(() -> new IllegalStateException("Seed pack " + pack + " has no 'seed' root"));
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read seed pack " + pack, e);
        }
    }

    private static void writeCredentials(Path file, List<String> lines) {
        try {
            Path dir = file.toAbsolutePath().getParent();
            if (dir != null) {
                Files.createDirectories(dir);
            }
            Files.write(file, lines, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to write demo credentials to " + file, e);
        }
    }
}
