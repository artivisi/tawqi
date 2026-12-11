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
    /** 32 random bytes, base64url without padding. */
    private static final String GENERATED_TOKEN = "[A-Za-z0-9_-]{43}";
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
        return store(name, documentTypeCodes, signerUsernames, KEY_MARKER + randomToken(32), randomToken(32), actor);
    }

    /**
     * A client with an API key and webhook secret given by the caller instead of generated: for a
     * sandbox seed pack, whose values are known to the client application's tests. Same format
     * as generated values: {@code tq_} and 43 base64url characters; a secret of 43 base64url
     * characters.
     */
    @Transactional
    public IssuedCredentials createWithCredentials(String name, Set<String> documentTypeCodes,
                                                   Set<String> signerUsernames, String apiKey, String webhookSecret,
                                                   String actor) {
        if (apiKey == null || !apiKey.matches(KEY_MARKER + GENERATED_TOKEN)) {
            throw new IllegalArgumentException("API client " + name + ": api key must be " + KEY_MARKER
                    + " followed by 43 base64url characters");
        }
        if (webhookSecret == null || !webhookSecret.matches(GENERATED_TOKEN)) {
            throw new IllegalArgumentException("API client " + name + ": webhook secret must be 43 base64url characters");
        }
        return store(name, documentTypeCodes, signerUsernames, apiKey, webhookSecret, actor);
    }

    private IssuedCredentials store(String name, Set<String> documentTypeCodes, Set<String> signerUsernames,
                                    String apiKey, String webhookSecret, String actor) {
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
    public void revoke(UUID clientId, String actor, String ipAddress) {
        ApiClient client = client(clientId);
        if (client.isRevoked()) {
            throw new Exceptions.ConflictException("API client " + client.getName() + " is already revoked");
        }
        client.revoke(actor, Instant.now());
        auditService.log("ApiClient", clientId, "REVOKED", actor, Map.of("name", client.getName()), ipAddress);
    }

    /**
     * Issues a new API key and webhook secret for {@code clientId}; the old key stops working
     * at commit. Returned once, like at creation.
     */
    @Transactional
    public IssuedCredentials replaceCredentials(UUID clientId, String actor, String ipAddress) {
        ApiClient client = client(clientId);
        if (client.isRevoked()) {
            throw new Exceptions.ConflictException("API client " + client.getName() + " is revoked");
        }
        String oldPrefix = client.getKeyPrefix();
        String apiKey = KEY_MARKER + randomToken(32);
        String webhookSecret = randomToken(32);
        client.replaceCredentials(apiKey.substring(0, 11),
                Commands.sha256Hex(apiKey.getBytes(StandardCharsets.UTF_8)),
                transit.encrypt(webhookSecretKey, webhookSecret), actor);
        auditService.log("ApiClient", clientId, "CREDENTIALS_REPLACED", actor,
                Map.of("name", client.getName(), "oldKeyPrefix", oldPrefix, "keyPrefix", client.getKeyPrefix()),
                ipAddress);
        return new IssuedCredentials(client, apiKey, webhookSecret);
    }

    /**
     * Replaces what {@code clientId} may do: document types it may submit, signers it may
     * address, and the portal return link (null for none).
     */
    @Transactional
    public void updateAccess(UUID clientId, Set<String> documentTypeCodes, Set<UUID> signerIds, String returnUrl,
                             String actor, String ipAddress) {
        ApiClient client = client(clientId);
        Set<String> typesBefore = new TreeSet<>();
        client.getDocumentTypes().forEach(t -> typesBefore.add(t.getCode()));
        Set<String> signersBefore = new TreeSet<>();
        client.getSigners().forEach(s -> signersBefore.add(s.getUsername()));
        client.getDocumentTypes().clear();
        for (String code : documentTypeCodes) {
            client.getDocumentTypes().add(documentTypeRepository.findById(code)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown document type: " + code)));
        }
        client.getSigners().clear();
        Set<String> signersAfter = new TreeSet<>();
        for (UUID id : signerIds) {
            Signer signer = signerRepository.findById(id)
                    .filter(s -> !s.isEnded())
                    .orElseThrow(() -> new IllegalArgumentException("Unknown or ended signer: " + id));
            client.getSigners().add(signer);
            signersAfter.add(signer.getUsername());
        }
        String returnBefore = client.getPortalReturnUrl();
        client.setPortalReturnUrl(returnUrl, actor);
        Map<String, Object> details = new java.util.LinkedHashMap<>();
        details.put("documentTypesBefore", typesBefore);
        details.put("documentTypesAfter", new TreeSet<>(documentTypeCodes));
        details.put("signersBefore", signersBefore);
        details.put("signersAfter", signersAfter);
        details.put("portalReturnUrlBefore", String.valueOf(returnBefore));
        details.put("portalReturnUrlAfter", String.valueOf(returnUrl));
        auditService.log("ApiClient", clientId, "ACCESS_UPDATED", actor, details, ipAddress);
    }

    private ApiClient client(UUID clientId) {
        return apiClientRepository.findById(clientId)
                .orElseThrow(() -> new Exceptions.NotFoundException("API client not found: " + clientId));
    }

    /** Lets {@code name} call the holder endpoints of the admin API. */
    @Transactional
    public void grantHolderAdmin(String name, String actor) {
        ApiClient client = apiClientRepository.findByName(name)
                .orElseThrow(() -> new IllegalArgumentException("Unknown API client: " + name));
        client.grantHolderAdmin(actor);
        auditService.log("ApiClient", client.getId(), "HOLDER_ADMIN_GRANTED", actor, Map.of("name", name), null);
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
