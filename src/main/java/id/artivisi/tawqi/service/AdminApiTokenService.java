package id.artivisi.tawqi.service;

import id.artivisi.tawqi.config.TawqiProperties;
import id.artivisi.tawqi.domain.AdminApiToken;
import id.artivisi.tawqi.domain.PortalAccount;
import id.artivisi.tawqi.repository.AdminApiTokenRepository;
import id.artivisi.tawqi.repository.PortalAccountRepository;
import id.artivisi.tawqi.service.Exceptions.InvalidRequestException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Personal admin API tokens. An admin issues one for a tool acting on their behalf (e.g. a coding
 * agent appointing holders from a folder of SKs). The token has the powers of
 * {@code /api/v1/admin/**} only, lives at most {@code tawqi.portal.admin-token-max-hours}, and
 * stops working when revoked or when its owner loses the admin role.
 */
@Service
public class AdminApiTokenService {

    /** Marks an admin token; application API keys start with {@code tq_}. */
    public static final String TOKEN_MARKER = "tqa_";
    private static final int PREFIX_LENGTH = 12;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Logger log = LoggerFactory.getLogger(AdminApiTokenService.class);

    private final AdminApiTokenRepository tokenRepository;
    private final PortalAccountRepository accountRepository;
    private final AdminService adminService;
    private final AuditService auditService;
    private final TawqiProperties properties;

    public AdminApiTokenService(AdminApiTokenRepository tokenRepository, PortalAccountRepository accountRepository,
                                AdminService adminService, AuditService auditService, TawqiProperties properties) {
        this.tokenRepository = tokenRepository;
        this.accountRepository = accountRepository;
        this.adminService = adminService;
        this.auditService = auditService;
        this.properties = properties;
    }

    /** The token is returned once; only its hash is stored. */
    public record IssuedToken(AdminApiToken token, String value) {
        @Override
        public String toString() {
            return "IssuedToken[" + token.getTokenPrefix() + "...]";
        }
    }

    /**
     * The credential behind an authenticated admin API request: a personal token (actor: the
     * owner's email) or an application credential (actor: {@code client:<name>}, {@code application}
     * true), which may call the holder endpoints only.
     */
    public record AdminApiPrincipal(String entityType, UUID credentialId, String email, boolean application) {
    }

    public record TokenRow(UUID id, String owner, String label, String prefix, Instant createdAt, Instant expiresAt,
                           Instant lastUsedAt, Instant revokedAt, String revokedBy, boolean usable) {
    }

    @Transactional
    public IssuedToken issue(UUID ownerAccountId, String label, Integer hours, String ipAddress) {
        adminService.requireAdmin(ownerAccountId);
        PortalAccount owner = accountRepository.findById(ownerAccountId).orElseThrow();
        validate(label, hours);
        byte[] random = new byte[32];
        RANDOM.nextBytes(random);
        return store(owner, label, hours, TOKEN_MARKER + Base64.getUrlEncoder().withoutPadding().encodeToString(random),
                ipAddress);
    }

    /**
     * A token whose value is given by the caller instead of generated: for a sandbox seed pack,
     * whose value is known to the client application's tests. Same rules as {@link #issue}; the
     * value has the generated format, {@code tqa_} and 43 base64url characters.
     */
    @Transactional
    public IssuedToken issueWithValue(UUID ownerAccountId, String label, Integer hours, String value,
                                      String ipAddress) {
        if (value == null || !value.matches(TOKEN_MARKER + "[A-Za-z0-9_-]{43}")) {
            throw new IllegalArgumentException("Admin token must be " + TOKEN_MARKER + " followed by 43 base64url characters");
        }
        adminService.requireAdmin(ownerAccountId);
        PortalAccount owner = accountRepository.findById(ownerAccountId).orElseThrow();
        validate(label, hours);
        return store(owner, label, hours, value, ipAddress);
    }

    private IssuedToken store(PortalAccount owner, String label, Integer hours, String value, String ipAddress) {
        Instant expiresAt = Instant.now().plus(Duration.ofHours(hours));
        AdminApiToken token = tokenRepository.save(new AdminApiToken(owner, label.trim(),
                value.substring(0, PREFIX_LENGTH), hash(value), expiresAt, owner.getEmail()));
        auditService.log("AdminApiToken", token.getId(), "ISSUED", owner.getEmail(), Map.of(
                "label", token.getLabel(), "prefix", token.getTokenPrefix(), "expiresAt", expiresAt.toString()),
                ipAddress);
        log.info("Admin API token {}... issued to {}, expires {}", token.getTokenPrefix(),
                LogText.clean(owner.getEmail()), expiresAt);
        return new IssuedToken(token, value);
    }

    private void validate(String label, Integer hours) {
        if (label == null || label.isBlank()) {
            throw new InvalidRequestException("label", "is required, e.g. the tool and the task");
        }
        if (label.trim().length() > 100) {
            throw new InvalidRequestException("label", "at most 100 characters");
        }
        int max = properties.portal().adminTokenMaxHours();
        if (hours == null || hours < 1 || hours > max) {
            throw new InvalidRequestException("hours", "1 to " + max);
        }
    }

    /** Any admin may revoke any token. */
    @Transactional
    public void revoke(UUID tokenId, String actor, String ipAddress) {
        AdminApiToken token = tokenRepository.findById(tokenId)
                .orElseThrow(() -> new Exceptions.NotFoundException("Admin API token not found: " + tokenId));
        if (token.getRevokedAt() != null) {
            throw new Exceptions.ConflictException("Token " + token.getTokenPrefix() + "... is already revoked");
        }
        token.revoke(actor, Instant.now());
        auditService.log("AdminApiToken", tokenId, "REVOKED", actor, Map.of(
                "owner", token.getOwner().getEmail(), "prefix", token.getTokenPrefix()), ipAddress);
        log.info("Admin API token {}... revoked by {}", token.getTokenPrefix(), LogText.clean(actor));
    }

    /** The principal for {@code value}, if the token is known, unexpired, unrevoked and its owner is an admin. */
    @Transactional
    public Optional<AdminApiPrincipal> authenticate(String value) {
        if (value == null || !value.startsWith(TOKEN_MARKER)) {
            return Optional.empty();
        }
        Instant now = Instant.now();
        return tokenRepository.findByTokenHash(hash(value))
                .filter(t -> t.isUsableAt(now))
                .filter(t -> t.getOwner().isAdmin())
                .map(t -> {
                    t.markUsed(now);
                    return new AdminApiPrincipal("AdminApiToken", t.getId(), t.getOwner().getEmail(), false);
                });
    }

    @Transactional(readOnly = true)
    public List<TokenRow> tokens() {
        Instant now = Instant.now();
        return tokenRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(t -> new TokenRow(t.getId(), t.getOwner().getEmail(), t.getLabel(), t.getTokenPrefix(),
                        t.getCreatedAt(), t.getExpiresAt(), t.getLastUsedAt(), t.getRevokedAt(), t.getRevokedBy(),
                        t.isUsableAt(now) && t.getOwner().isAdmin()))
                .toList();
    }

    private static String hash(String value) {
        return Commands.sha256Hex(value.getBytes(StandardCharsets.UTF_8));
    }
}
