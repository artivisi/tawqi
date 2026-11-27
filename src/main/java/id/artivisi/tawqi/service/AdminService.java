package id.artivisi.tawqi.service;

import id.artivisi.tawqi.domain.ApiClient;
import id.artivisi.tawqi.domain.DocumentType;
import id.artivisi.tawqi.domain.PortalAccount;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.domain.SignerCertificate;
import id.artivisi.tawqi.repository.ApiClientRepository;
import id.artivisi.tawqi.repository.DocumentTypeRepository;
import id.artivisi.tawqi.repository.PortalAccountRepository;
import id.artivisi.tawqi.repository.SignerCertificateRepository;
import id.artivisi.tawqi.repository.SignerRepository;
import id.artivisi.tawqi.service.Exceptions.ConflictException;
import id.artivisi.tawqi.service.Exceptions.InvalidRequestException;
import id.artivisi.tawqi.service.Exceptions.NotFoundException;
import id.artivisi.tawqi.service.PortalAccountService.IdentityCheck;
import id.artivisi.tawqi.service.PortalAccountService.PersonalSignerRegistration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Changes made on the admin pages (docs/manual/01-admin.md). Every change is audited with the
 * admin's email and IP address. An admin acting on their own account is allowed and recorded
 * as a separate SELF_ACTION entry.
 */
@Service
public class AdminService {

    private static final Logger log = LoggerFactory.getLogger(AdminService.class);
    private static final Pattern USERNAME = Pattern.compile("^[a-z0-9][a-z0-9.-]*$");
    private static final Pattern DOCUMENT_TYPE_CODE = Pattern.compile("^[A-Z][A-Z0-9_]*$");
    private static final Pattern CLIENT_NAME = Pattern.compile("^[a-z0-9][a-z0-9-]*$");
    private static final Pattern RETURN_URL = Pattern.compile("^https?://[^/?#]+/.*$");

    private final PortalAccountRepository accountRepository;
    private final SignerRepository signerRepository;
    private final SignerCertificateRepository certificateRepository;
    private final DocumentTypeRepository documentTypeRepository;
    private final ApiClientRepository apiClientRepository;
    private final PortalAccountService portalAccountService;
    private final SignerService signerService;
    private final ApiClientService apiClientService;
    private final OpenBaoPkiService openBaoPkiService;
    private final AuditService auditService;

    public AdminService(PortalAccountRepository accountRepository, SignerRepository signerRepository,
                        SignerCertificateRepository certificateRepository,
                        DocumentTypeRepository documentTypeRepository, ApiClientRepository apiClientRepository,
                        PortalAccountService portalAccountService, SignerService signerService,
                        ApiClientService apiClientService, OpenBaoPkiService openBaoPkiService,
                        AuditService auditService) {
        this.accountRepository = accountRepository;
        this.signerRepository = signerRepository;
        this.certificateRepository = certificateRepository;
        this.documentTypeRepository = documentTypeRepository;
        this.apiClientRepository = apiClientRepository;
        this.portalAccountService = portalAccountService;
        this.signerService = signerService;
        this.apiClientService = apiClientService;
        this.openBaoPkiService = openBaoPkiService;
        this.auditService = auditService;
    }

    /** Throws when {@code accountId} is not (or no longer) an admin; checked on every admin request. */
    @Transactional(readOnly = true)
    public void requireAdmin(UUID accountId) {
        PortalAccount account = accountRepository.findById(accountId)
                .orElseThrow(() -> new Exceptions.NotPermittedException("No portal account " + accountId));
        if (!account.isAdmin()) {
            throw new Exceptions.NotPermittedException(account.getEmail() + " is not an admin");
        }
    }

    // ---------------------------------------------------------------- admins

    /**
     * Grants the admin role to {@code email}, creating the account when the person holds no
     * position. The email must be on an allowed domain, like an official's.
     */
    @Transactional
    public PortalAccount grantAdmin(String email, String actor, String ipAddress) {
        String normalized = PortalAccount.normalizeEmail(email);
        portalAccountService.requireAllowedDomain(normalized);
        PortalAccount account = accountRepository.findByEmail(normalized)
                .orElseGet(() -> accountRepository.save(PortalAccount.create(normalized, actor)));
        if (account.isAdmin()) {
            throw new ConflictException(normalized + " is already an admin");
        }
        account.grantAdmin(Instant.now(), actor);
        auditService.log("PortalAccount", account.getId(), "ADMIN_GRANTED", actor, Map.of("email", normalized),
                ipAddress);
        flagSelf(account, "ADMIN_GRANTED", actor, ipAddress);
        log.info("Admin role granted to {} by {}", normalized, actor);
        return account;
    }

    /** Removes the admin role. The last admin cannot be removed: nobody could grant it again. */
    @Transactional
    public void revokeAdmin(UUID accountId, String actor, String ipAddress) {
        PortalAccount account = account(accountId);
        if (!account.isAdmin()) {
            throw new ConflictException(account.getEmail() + " is not an admin");
        }
        if (accountRepository.countByAdminGrantedAtIsNotNull() <= 1) {
            throw new ConflictException(account.getEmail() + " is the last admin");
        }
        account.revokeAdmin(actor);
        auditService.log("PortalAccount", accountId, "ADMIN_REVOKED", actor, Map.of("email", account.getEmail()),
                ipAddress);
        flagSelf(account, "ADMIN_REVOKED", actor, ipAddress);
        log.info("Admin role revoked from {} by {}", account.getEmail(), actor);
    }

    // ---------------------------------------------------------------- officials

    /** Records the in-person identity check (manual §1.2). Recorded once per person. */
    @Transactional
    public void recordIdentityCheck(UUID accountId, IdentityCheck check, String actor, String ipAddress) {
        requireText(check.checkedBy(), "checkedBy");
        requireText(check.documents(), "documents");
        if (check.checkedAt() == null) {
            throw new InvalidRequestException("checkedAt", "required");
        }
        if (check.checkedAt().isAfter(Instant.now())) {
            throw new InvalidRequestException("checkedAt", "is in the future");
        }
        PortalAccount account = account(accountId);
        if (account.isIdentityChecked()) {
            throw new ConflictException("Identity of " + account.getEmail() + " was checked at "
                    + account.getIdentityCheckedAt());
        }
        account.recordIdentityCheck(check.checkedAt(), check.checkedBy().trim(), check.documents().trim(), actor);
        auditService.log("PortalAccount", accountId, "IDENTITY_CHECKED", actor, Map.of(
                "checkedAt", check.checkedAt().toString(), "checkedBy", check.checkedBy().trim(),
                "documents", check.documents().trim()), ipAddress);
        flagSelf(account, "IDENTITY_CHECKED", actor, ipAddress);
    }

    @Transactional
    public void resetTotp(UUID accountId, String actor, String ipAddress) {
        PortalAccount account = account(accountId);
        if (!account.isTotpEnrolled()) {
            throw new ConflictException(account.getEmail() + " has no authenticator enrolled");
        }
        account.resetTotp(actor);
        auditService.log("PortalAccount", accountId, "TOTP_RESET", actor, Map.of(), ipAddress);
        flagSelf(account, "TOTP_RESET", actor, ipAddress);
    }

    /** Registers one position (manual §1.1). Returns the person's account. */
    @Transactional
    public PortalAccount registerPosition(PersonalSignerRegistration r, String actor, String ipAddress) {
        requireUsername(r.username());
        requireText(r.displayName(), "displayName");
        requireText(r.position(), "position");
        requireText(r.appointmentSkNumber(), "appointmentSkNumber");
        requireDates(r.appointmentSkDate(), r.termStart(), r.termEnd());
        if (r.documentTypes().isEmpty()) {
            throw new InvalidRequestException("documentTypes", "choose at least one");
        }
        Signer signer = portalAccountService.registerPersonalSigner(r, actor);
        PortalAccount account = signer.getPortalAccount();
        auditService.log("Signer", signer.getId(), "REGISTERED_ON_ADMIN_PAGE", actor,
                Map.of("username", signer.getUsername(), "email", account.getEmail()), ipAddress);
        flagSelf(account, "POSITION_REGISTERED", actor, ipAddress);
        return account;
    }

    /** One institutional key (manual §3.1). The certificate is issued at creation. */
    public record InstitutionalRegistration(String username, String displayName, String unitName,
                                            String authorisingSkNumber, LocalDate authorisingSkDate,
                                            String accountablePosition, Set<String> documentTypes,
                                            Set<String> apiClients) {
    }

    @Transactional
    public Signer createInstitutional(InstitutionalRegistration r, String actor, String ipAddress) {
        requireUsername(r.username());
        requireText(r.displayName(), "displayName");
        requireText(r.unitName(), "unitName");
        requireText(r.authorisingSkNumber(), "authorisingSkNumber");
        requireText(r.accountablePosition(), "accountablePosition");
        if (r.authorisingSkDate() == null) {
            throw new InvalidRequestException("authorisingSkDate", "required");
        }
        if (r.documentTypes().isEmpty()) {
            throw new InvalidRequestException("documentTypes", "choose at least one");
        }
        Signer signer = signerService.create(Signer.institutional(r.username(), r.displayName().trim(),
                r.unitName().trim(), r.authorisingSkNumber().trim(), r.authorisingSkDate(),
                r.accountablePosition().trim(), actor), r.documentTypes(), actor);
        for (String clientName : r.apiClients()) {
            ApiClient client = apiClientRepository.findByName(clientName)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown API client: " + clientName));
            client.getSigners().add(signer);
            auditService.log("ApiClient", client.getId(), "SIGNER_GRANTED", actor,
                    Map.of("signer", signer.getUsername()), ipAddress);
        }
        signerService.issueCertificate(signer, actor);
        log.info("Institutional key {} created by {}", signer.getUsername(), actor);
        return signer;
    }

    /** Replaces the document types a signer may sign. */
    @Transactional
    public void replaceSignerDocumentTypes(UUID signerId, Set<String> codes, String actor, String ipAddress) {
        Signer signer = signer(signerId);
        if (signer.isEnded()) {
            throw new ConflictException("Signer " + signer.getUsername() + " has ended");
        }
        if (codes.isEmpty()) {
            throw new InvalidRequestException("documentTypes", "choose at least one");
        }
        Set<String> before = new TreeSet<>();
        signer.getAllowedDocumentTypes().forEach(t -> before.add(t.getCode()));
        signer.getAllowedDocumentTypes().clear();
        for (String code : codes) {
            signer.getAllowedDocumentTypes().add(documentType(code));
        }
        signer.setUpdatedBy(actor);
        auditService.log("Signer", signerId, "DOCUMENT_TYPES_REPLACED", actor,
                Map.of("before", before, "after", new TreeSet<>(codes)), ipAddress);
    }

    /**
     * Ends a position or institutional key (manual §2): the signer can no longer sign and its
     * certificate is revoked in OpenBao, so it appears on the CRL. Documents signed before stay valid.
     */
    @Transactional
    public void endSigner(UUID signerId, String reason, String actor, String ipAddress) {
        requireText(reason, "reason");
        Signer signer = signer(signerId);
        if (signer.isEnded()) {
            throw new ConflictException("Signer " + signer.getUsername() + " has already ended");
        }
        Instant now = Instant.now();
        signer.end(reason.trim(), actor, now);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("username", signer.getUsername());
        details.put("reason", reason.trim());
        SignerCertificate cert = certificateRepository.findBySignerAndActiveTrue(signer).orElse(null);
        if (cert != null) {
            cert.revoke(reason.trim(), now, actor);
            openBaoPkiService.revokeCertificate(cert.getCertificateSerial());
            details.put("revokedCertificate", cert.getCertificateSerial());
        }
        auditService.log("Signer", signerId, "ENDED", actor, details, ipAddress);
        if (signer.getPortalAccount() != null) {
            flagSelf(signer.getPortalAccount(), "SIGNER_ENDED", actor, ipAddress);
        }
        log.info("Signer {} ended by {}; certificate {}", signer.getUsername(), actor,
                cert == null ? "none (not activated)" : cert.getCertificateSerial() + " revoked");
    }

    // ---------------------------------------------------------------- document types

    @Transactional
    public void createDocumentType(String code, String name, String actor, String ipAddress) {
        if (code == null || !DOCUMENT_TYPE_CODE.matcher(code).matches()) {
            throw new InvalidRequestException("code", "capital letters, digits and _ , starting with a letter");
        }
        requireText(name, "name");
        if (documentTypeRepository.existsById(code)) {
            throw new ConflictException("Document type " + code + " exists");
        }
        documentTypeRepository.save(new DocumentType(code, name.trim(), actor));
        auditService.log("DocumentType", UUID.nameUUIDFromBytes(code.getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                "CREATED", actor, Map.of("code", code, "name", name.trim()), ipAddress);
    }

    @Transactional
    public void renameDocumentType(String code, String name, String actor, String ipAddress) {
        requireText(name, "name");
        DocumentType type = documentType(code);
        String before = type.getName();
        type.setName(name.trim(), actor);
        auditService.log("DocumentType", UUID.nameUUIDFromBytes(code.getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                "RENAMED", actor, Map.of("code", code, "before", before, "after", name.trim()), ipAddress);
    }

    // ---------------------------------------------------------------- applications

    @Transactional
    public ApiClientService.IssuedCredentials createApiClient(String name, Set<String> documentTypes,
                                                              String returnUrl, String actor, String ipAddress) {
        if (name == null || !CLIENT_NAME.matcher(name).matches()) {
            throw new InvalidRequestException("name", "lowercase letters, digits and -");
        }
        if (apiClientRepository.existsByName(name)) {
            throw new ConflictException("API client " + name + " exists");
        }
        String url = returnUrl(returnUrl);
        ApiClientService.IssuedCredentials issued = apiClientService.create(name, documentTypes, Set.of(), actor);
        issued.client().setPortalReturnUrl(url, actor);
        auditService.log("ApiClient", issued.client().getId(), "CREATED_ON_ADMIN_PAGE", actor,
                Map.of("name", name, "portalReturnUrl", String.valueOf(url)), ipAddress);
        return issued;
    }

    @Transactional
    public void updateApiClientAccess(UUID clientId, Set<String> documentTypes, Set<UUID> signerIds,
                                      String returnUrl, String actor, String ipAddress) {
        apiClientService.updateAccess(clientId, documentTypes, signerIds, returnUrl(returnUrl), actor, ipAddress);
    }

    // ---------------------------------------------------------------- helpers

    /** Records that {@code actor} acted on their own account; allowed, reported in the audit log. */
    private void flagSelf(PortalAccount subject, String action, String actor, String ipAddress) {
        if (subject.getEmail().equalsIgnoreCase(actor)) {
            auditService.log("PortalAccount", subject.getId(), "SELF_ACTION", actor, Map.of("action", action),
                    ipAddress);
            log.warn("Admin {} performed {} on their own account", actor, action);
        }
    }

    private String returnUrl(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        String trimmed = url.trim();
        if (!RETURN_URL.matcher(trimmed).matches()) {
            throw new InvalidRequestException("portalReturnUrl", "absolute http(s) URL with a path, e.g. https://app.example/");
        }
        return trimmed;
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new InvalidRequestException(field, "required");
        }
    }

    private void requireUsername(String username) {
        if (username == null || !USERNAME.matcher(username).matches()) {
            throw new InvalidRequestException("username", "lowercase letters, digits, . and -");
        }
        if (signerRepository.existsByUsername(username)) {
            throw new ConflictException("Signer username " + username + " exists");
        }
    }

    private static void requireDates(LocalDate skDate, LocalDate termStart, LocalDate termEnd) {
        if (skDate == null) {
            throw new InvalidRequestException("appointmentSkDate", "required");
        }
        if (termStart == null || termEnd == null) {
            throw new InvalidRequestException("term", "start and end are required");
        }
        if (!termEnd.isAfter(termStart)) {
            throw new InvalidRequestException("term", "end must be after start");
        }
    }

    private PortalAccount account(UUID id) {
        return accountRepository.findById(id).orElseThrow(() -> new NotFoundException("Portal account not found: " + id));
    }

    private Signer signer(UUID id) {
        return signerRepository.findById(id).orElseThrow(() -> new NotFoundException("Signer not found: " + id));
    }

    private DocumentType documentType(String code) {
        return documentTypeRepository.findById(code)
                .orElseThrow(() -> new NotFoundException("Document type not found: " + code));
    }
}
