package id.artivisi.tawqi.service;

import id.artivisi.tawqi.config.TawqiProperties;
import id.artivisi.tawqi.domain.ApiClient;
import id.artivisi.tawqi.domain.DocumentType;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.repository.ApiClientRepository;
import id.artivisi.tawqi.repository.DocumentTypeRepository;
import id.artivisi.tawqi.repository.SignerRepository;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.vault.core.VaultTemplate;
import org.springframework.vault.core.VaultTransitOperations;

/**
 * API keys for client applications (docs/manual/01-admin.md §3.2). The key and the webhook
 * secret are returned once at creation. Only the key's SHA-256 is stored; the webhook secret
 * is stored encrypted by OpenBao Transit because Tawqi needs it to sign webhook calls.
 */
@Service
public class ApiClientService {

    private static final String KEY_MARKER = "tq_";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ApiClientRepository apiClientRepository;
    private final DocumentTypeRepository documentTypeRepository;
    private final SignerRepository signerRepository;
    private final VaultTransitOperations transit;
    private final AuditService auditService;
    private final String webhookSecretKey;

    public ApiClientService(ApiClientRepository apiClientRepository, DocumentTypeRepository documentTypeRepository,
                            SignerRepository signerRepository, VaultTemplate openBaoTemplate,
                            AuditService auditService, TawqiProperties properties) {
        this.apiClientRepository = apiClientRepository;
        this.documentTypeRepository = documentTypeRepository;
        this.signerRepository = signerRepository;
        this.transit = openBaoTemplate.opsForTransit(properties.openbao().transitMount());
        this.auditService = auditService;
        this.webhookSecretKey = properties.openbao().webhookSecretKey();
    }

    /** Plaintext credentials, available only in the creation response. */
    public record IssuedCredentials(ApiClient client, String apiKey, String webhookSecret) {
    }

    @Transactional
    public IssuedCredentials create(String name, Set<String> documentTypeCodes, Set<String> signerUsernames,
                                    String actor) {
        String apiKey = KEY_MARKER + randomToken(32);
        String webhookSecret = randomToken(32);
        ApiClient client = new ApiClient(name, apiKey.substring(0, 11), Commands.sha256Hex(apiKey.getBytes(StandardCharsets.UTF_8)),
                transit.encrypt(webhookSecretKey, webhookSecret), actor);
        for (String code : documentTypeCodes) {
            DocumentType type = documentTypeRepository.findById(code)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown document type: " + code));
            client.getDocumentTypes().add(type);
        }
        for (String username : signerUsernames) {
            Signer signer = signerRepository.findByUsernameAndDeletedAtIsNull(username)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown signer: " + username));
            client.getSigners().add(signer);
        }
        ApiClient saved = apiClientRepository.save(client);
        auditService.log("ApiClient", saved.getId(), "CREATED", actor, Map.of(
                "name", name, "keyPrefix", saved.getKeyPrefix(),
                "documentTypes", documentTypeCodes, "signers", signerUsernames), null);
        return new IssuedCredentials(saved, apiKey, webhookSecret);
    }

    /** Replaces the document types {@code name} may submit; documents already submitted are unaffected. */
    @Transactional
    public void replaceDocumentTypes(String name, Set<String> documentTypeCodes, String actor) {
        ApiClient client = apiClientRepository.findByName(name)
                .orElseThrow(() -> new IllegalArgumentException("Unknown API client: " + name));
        Set<String> before = new TreeSet<>();
        client.getDocumentTypes().forEach(t -> before.add(t.getCode()));
        client.getDocumentTypes().clear();
        for (String code : documentTypeCodes) {
            client.getDocumentTypes().add(documentTypeRepository.findById(code)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown document type: " + code)));
        }
        client.setUpdatedBy(actor);
        auditService.log("ApiClient", client.getId(), "DOCUMENT_TYPES_REPLACED", actor,
                Map.of("before", before, "after", new TreeSet<>(documentTypeCodes)), null);
    }

    @Transactional
    public void revoke(UUID clientId, String actor) {
        ApiClient client = apiClientRepository.findById(clientId)
                .orElseThrow(() -> new Exceptions.NotFoundException("API client not found: " + clientId));
        client.revoke(actor, Instant.now());
        auditService.log("ApiClient", clientId, "REVOKED", actor, Map.of("name", client.getName()), null);
    }

    /** The active client holding {@code apiKey}, if any. */
    @Transactional(readOnly = true)
    public Optional<ApiClient> authenticate(String apiKey) {
        if (apiKey == null || !apiKey.startsWith(KEY_MARKER)) {
            return Optional.empty();
        }
        return apiClientRepository.findByKeyHash(Commands.sha256Hex(apiKey.getBytes(StandardCharsets.UTF_8)))
                .filter(c -> !c.isRevoked());
    }

    public String webhookSecret(ApiClient client) {
        return transit.decrypt(webhookSecretKey, client.getWebhookSecretCiphertext());
    }

    private static String randomToken(int bytes) {
        byte[] b = new byte[bytes];
        RANDOM.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }
}
