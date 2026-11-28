package id.artivisi.tawqi.service;

import id.artivisi.tawqi.config.OpenBaoHealthIndicator;
import id.artivisi.tawqi.config.TawqiProperties;
import id.artivisi.tawqi.domain.ApiClient;
import id.artivisi.tawqi.domain.AuditEntry;
import id.artivisi.tawqi.domain.Document;
import id.artivisi.tawqi.domain.DocumentStatus;
import id.artivisi.tawqi.domain.DocumentType;
import id.artivisi.tawqi.domain.MailMessage;
import id.artivisi.tawqi.domain.PortalAccount;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.domain.SignerCertificate;
import id.artivisi.tawqi.domain.SignerType;
import id.artivisi.tawqi.domain.SigningRequest;
import id.artivisi.tawqi.domain.SigningRequestStatus;
import id.artivisi.tawqi.domain.WebhookDelivery;
import id.artivisi.tawqi.repository.ApiClientRepository;
import id.artivisi.tawqi.repository.AuditEntryRepository;
import id.artivisi.tawqi.repository.DocumentRepository;
import id.artivisi.tawqi.repository.DocumentTypeRepository;
import id.artivisi.tawqi.repository.MailMessageRepository;
import id.artivisi.tawqi.repository.PortalAccountRepository;
import id.artivisi.tawqi.repository.SignerCertificateRepository;
import id.artivisi.tawqi.repository.SignerRepository;
import id.artivisi.tawqi.repository.SigningRequestRepository;
import id.artivisi.tawqi.repository.SigningWorkflowRepository;
import id.artivisi.tawqi.repository.WebhookDeliveryRepository;
import id.artivisi.tawqi.service.Exceptions.NotFoundException;
import jakarta.persistence.criteria.Predicate;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.CRLException;
import java.security.cert.X509CRL;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Read models for the admin pages. Built inside a transaction (open-in-view is off), so
 * templates receive plain records and never touch lazy associations.
 */
@Service
@Transactional(readOnly = true)
public class AdminQueryService {

    public static final int PAGE_SIZE = 50;

    private final PortalAccountRepository accountRepository;
    private final SignerRepository signerRepository;
    private final SignerCertificateRepository certificateRepository;
    private final DocumentTypeRepository documentTypeRepository;
    private final ApiClientRepository apiClientRepository;
    private final DocumentRepository documentRepository;
    private final SigningWorkflowRepository workflowRepository;
    private final SigningRequestRepository requestRepository;
    private final AuditEntryRepository auditRepository;
    private final MailMessageRepository mailRepository;
    private final WebhookDeliveryRepository webhookRepository;
    private final OpenBaoPkiService openBaoPkiService;
    private final OpenBaoHealthIndicator openBaoHealth;
    private final JsonMapper jsonMapper;
    private final TawqiProperties properties;

    public AdminQueryService(PortalAccountRepository accountRepository, SignerRepository signerRepository,
                             SignerCertificateRepository certificateRepository,
                             DocumentTypeRepository documentTypeRepository, ApiClientRepository apiClientRepository,
                             DocumentRepository documentRepository, SigningWorkflowRepository workflowRepository,
                             SigningRequestRepository requestRepository, AuditEntryRepository auditRepository,
                             MailMessageRepository mailRepository, WebhookDeliveryRepository webhookRepository,
                             OpenBaoPkiService openBaoPkiService, OpenBaoHealthIndicator openBaoHealth,
                             JsonMapper jsonMapper, TawqiProperties properties) {
        this.accountRepository = accountRepository;
        this.signerRepository = signerRepository;
        this.certificateRepository = certificateRepository;
        this.documentTypeRepository = documentTypeRepository;
        this.apiClientRepository = apiClientRepository;
        this.documentRepository = documentRepository;
        this.workflowRepository = workflowRepository;
        this.requestRepository = requestRepository;
        this.auditRepository = auditRepository;
        this.mailRepository = mailRepository;
        this.webhookRepository = webhookRepository;
        this.openBaoPkiService = openBaoPkiService;
        this.openBaoHealth = openBaoHealth;
        this.jsonMapper = jsonMapper;
        this.properties = properties;
    }

    // ---------------------------------------------------------------- overview

    public record Overview(long accounts, long awaitingIdentityCheck, long positionsAwaitingActivation,
                           long documentsPending, long mailFailed, long webhooksFailed, boolean openBaoUp) {
    }

    public Overview overview() {
        long awaitingActivation = signerRepository.findByDeletedAtIsNullOrderByUsernameAsc().stream()
                .filter(s -> s.getType() == SignerType.PERSONAL)
                .filter(s -> certificateRepository.findBySignerAndActiveTrue(s).isEmpty())
                .count();
        return new Overview(accountRepository.count(), accountRepository.countByIdentityCheckedAtIsNull(),
                awaitingActivation, documentRepository.countByStatusAndDeletedAtIsNull(DocumentStatus.PENDING),
                mailRepository.countByStatus(MailMessage.Status.FAILED),
                webhookRepository.countByStatus(WebhookDelivery.Status.FAILED), openBaoUp());
    }

    // ---------------------------------------------------------------- accounts and signers

    public enum SignerState { AWAITING_ACTIVATION, ACTIVE, OUT_OF_TERM, ENDED }

    public record SignerRow(UUID id, SignerType type, String username, String displayName, String roleLabel,
                            String skNumber, LocalDate skDate, LocalDate termStart, LocalDate termEnd,
                            String accountablePosition, UUID accountId, String email, List<String> documentTypes,
                            List<String> apiClients, SignerState state, Instant consentAcceptedAt,
                            Instant endedAt, String endReason, String endedBy, long pendingRequests) {
    }

    public record AccountRow(UUID id, String email, boolean admin, boolean identityChecked, boolean totpEnrolled,
                             Instant lastLoginAt, List<String> positions, long awaitingActivation) {
    }

    public record AccountDetail(UUID id, String email, boolean oidcBound, Instant identityCheckedAt,
                                String identityCheckedBy, String identityDocuments, Instant totpEnrolledAt,
                                Instant totpLockedUntil, Instant lastLoginAt, Instant adminGrantedAt,
                                String adminGrantedBy, List<SignerRow> positions, List<AuditRow> audit) {
        public boolean admin() {
            return adminGrantedAt != null;
        }
    }

    /** Accounts holding at least one position, current or ended. Admin-only accounts are on {@link #admins()}. */
    public List<AccountRow> accounts() {
        List<AccountRow> rows = new ArrayList<>();
        for (PortalAccount a : accountRepository.findAllByOrderByEmailAsc()) {
            if (a.getSigners().isEmpty()) {
                continue;
            }
            List<SignerRow> positions = a.getSigners().stream().map(this::signerRow).toList();
            rows.add(new AccountRow(a.getId(), a.getEmail(), a.isAdmin(), a.isIdentityChecked(), a.isTotpEnrolled(),
                    a.getLastLoginAt(),
                    positions.stream().filter(p -> p.state() != SignerState.ENDED).map(SignerRow::roleLabel).toList(),
                    positions.stream().filter(p -> p.state() == SignerState.AWAITING_ACTIVATION).count()));
        }
        return rows;
    }

    public record AdminRow(UUID id, String email, Instant grantedAt, String grantedBy, Instant lastLoginAt,
                           boolean holdsPosition) {
    }

    public List<AdminRow> admins() {
        return accountRepository.findAllByOrderByEmailAsc().stream().filter(PortalAccount::isAdmin)
                .map(a -> new AdminRow(a.getId(), a.getEmail(), a.getAdminGrantedAt(), a.getAdminGrantedBy(),
                        a.getLastLoginAt(), !a.getSigners().isEmpty()))
                .toList();
    }

    public AccountDetail account(UUID id) {
        PortalAccount a = accountRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Portal account not found: " + id));
        List<SignerRow> positions = a.getSigners().stream()
                .sorted(Comparator.comparing(Signer::getCreatedAt))
                .map(this::signerRow).toList();
        List<AuditRow> audit = new ArrayList<>(auditRows(auditRepository
                .findByEntityTypeAndEntityIdOrderByCreatedAtDesc("PortalAccount", id)));
        return new AccountDetail(a.getId(), a.getEmail(), a.getOidcSubject() != null, a.getIdentityCheckedAt(),
                a.getIdentityCheckedBy(), a.getIdentityDocuments(), a.getTotpEnrolledAt(), a.getTotpLockedUntil(),
                a.getLastLoginAt(), a.getAdminGrantedAt(), a.getAdminGrantedBy(), positions, audit);
    }

    public List<SignerRow> institutionalSigners() {
        return signerRepository.findByTypeOrderByDisplayNameAsc(SignerType.INSTITUTIONAL).stream()
                .map(this::signerRow).toList();
    }

    /** Signers that have not ended, for the API client access form. */
    public List<SignerRow> activeSigners() {
        return signerRepository.findByDeletedAtIsNullOrderByUsernameAsc().stream().map(this::signerRow).toList();
    }

    public record SignerDetail(SignerRow signer, List<CertificateRow> certificates, List<AuditRow> audit) {
    }

    public SignerDetail signer(UUID id) {
        Signer s = signerRepository.findById(id).orElseThrow(() -> new NotFoundException("Signer not found: " + id));
        return new SignerDetail(signerRow(s),
                certificateRepository.findBySignerOrderByIssuedAtDesc(s).stream().map(this::certificateRow).toList(),
                auditRows(auditRepository.findByEntityTypeAndEntityIdOrderByCreatedAtDesc("Signer", id)));
    }

    private SignerRow signerRow(Signer s) {
        List<String> clients = apiClientRepository.findAllByOrderByNameAsc().stream()
                .filter(c -> c.getSigners().contains(s)).map(ApiClient::getName).toList();
        PortalAccount account = s.getPortalAccount();
        return new SignerRow(s.getId(), s.getType(), s.getUsername(), s.getDisplayName(), s.roleLabel(),
                s.getType() == SignerType.PERSONAL ? s.getAppointmentSkNumber() : s.getAuthorisingSkNumber(),
                s.getType() == SignerType.PERSONAL ? s.getAppointmentSkDate() : s.getAuthorisingSkDate(),
                s.getTermStart(), s.getTermEnd(), s.getAccountablePosition(),
                account == null ? null : account.getId(), account == null ? null : account.getEmail(),
                s.getAllowedDocumentTypes().stream().map(DocumentType::getCode).sorted().toList(), clients,
                state(s), s.getConsentAcceptedAt(), s.getDeletedAt(), s.getEndReason(), s.getEndedBy(),
                requestRepository.countBySignerAndStatus(s, SigningRequestStatus.PENDING));
    }

    private SignerState state(Signer s) {
        if (s.isEnded()) {
            return SignerState.ENDED;
        }
        if (certificateRepository.findBySignerAndActiveTrue(s).isPresent()) {
            return SignerState.ACTIVE;
        }
        if (s.getType() == SignerType.PERSONAL && !s.isInTerm(LocalDate.now(zone()))) {
            return SignerState.OUT_OF_TERM;
        }
        return SignerState.AWAITING_ACTIVATION;
    }

    // ---------------------------------------------------------------- document types and clients

    public record DocumentTypeRow(String code, String name) {
    }

    public List<DocumentTypeRow> documentTypes() {
        return documentTypeRepository.findAllByOrderByNameAsc().stream()
                .map(t -> new DocumentTypeRow(t.getCode(), t.getName())).toList();
    }

    public record ClientRow(UUID id, String name, String keyPrefix, Instant createdAt, Instant revokedAt,
                            String revokedBy, String portalReturnUrl, List<String> documentTypes,
                            List<UUID> signerIds, List<String> signers) {
        public boolean revoked() {
            return revokedAt != null;
        }
    }

    public List<ClientRow> clients() {
        return apiClientRepository.findAllByOrderByNameAsc().stream().map(this::clientRow).toList();
    }

    public record ClientDetail(ClientRow client, List<AuditRow> audit) {
    }

    public ClientDetail client(UUID id) {
        ApiClient c = apiClientRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("API client not found: " + id));
        return new ClientDetail(clientRow(c),
                auditRows(auditRepository.findByEntityTypeAndEntityIdOrderByCreatedAtDesc("ApiClient", id)));
    }

    private ClientRow clientRow(ApiClient c) {
        List<Signer> signers = c.getSigners().stream().sorted(Comparator.comparing(Signer::getUsername)).toList();
        return new ClientRow(c.getId(), c.getName(), c.getKeyPrefix(), c.getCreatedAt(), c.getRevokedAt(),
                c.getRevokedBy(), c.getPortalReturnUrl(),
                c.getDocumentTypes().stream().map(DocumentType::getCode).sorted().toList(),
                signers.stream().map(Signer::getId).toList(), signers.stream().map(Signer::getUsername).toList());
    }

    // ---------------------------------------------------------------- documents

    public record DocumentRow(UUID id, String documentCode, String title, String documentType, String subjectName,
                              DocumentStatus status, String client, Instant createdAt, Instant signedAt) {
    }

    public record DocumentPage(List<DocumentRow> rows, int page, int totalPages, long total) {
    }

    /** {@code query}: part of the document code, title or subject name; {@code status} null for all. */
    public DocumentPage documents(String query, DocumentStatus status, int page) {
        Specification<Document> spec = (root, q, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.isNull(root.get("deletedAt")));
            if (query != null && !query.isBlank()) {
                String like = "%" + query.trim().toLowerCase(Locale.ROOT) + "%";
                p.add(cb.or(cb.like(cb.lower(root.get("documentCode")), like),
                        cb.like(cb.lower(root.get("title")), like),
                        cb.like(cb.lower(root.get("subjectName")), like)));
            }
            if (status != null) {
                p.add(cb.equal(root.get("status"), status));
            }
            return cb.and(p.toArray(Predicate[]::new));
        };
        Page<Document> result = documentRepository.findAll(spec,
                PageRequest.of(page, PAGE_SIZE, Sort.by(Sort.Direction.DESC, "createdAt")));
        return new DocumentPage(result.map(d -> new DocumentRow(d.getId(), d.getDocumentCode(), d.getTitle(),
                d.getDocumentType().getName(), d.getSubjectName(), d.getStatus(),
                d.getApiClient() == null ? d.getSubmittedBy() : d.getApiClient().getName(), d.getCreatedAt(),
                d.getSignedAt())).getContent(), page, result.getTotalPages(), result.getTotalElements());
    }

    public record RequestRow(int sequenceOrder, String username, String displayName, String roleLabel,
                             SigningRequestStatus status, Instant signedAt, String rejectionReason) {
    }

    public record DocumentDetail(UUID id, String documentCode, String title, String documentType,
                                 String subjectName, String subjectIdentifier, String subjectIdentifierLabel,
                                 LocalDate issueDate, DocumentStatus status, String client, String externalReference,
                                 String requestedByUser, String requestedByUnit, Instant createdAt, Instant signedAt,
                                 Instant revokedAt, String revokedBy, String revocationReason, String verifyUrl,
                                 String signedSha256, List<RequestRow> requests, List<WebhookRow> webhooks,
                                 List<MailRow> mails, List<AuditRow> audit) {
        public boolean revocable() {
            return status == DocumentStatus.SIGNED;
        }

        public boolean issued() {
            return status == DocumentStatus.SIGNED || status == DocumentStatus.REVOKED;
        }
    }

    public DocumentDetail document(UUID id) {
        Document d = documentRepository.findById(id).filter(x -> x.getDeletedAt() == null)
                .orElseThrow(() -> new NotFoundException("Document not found: " + id));
        List<RequestRow> requests = workflowRepository.findByDocument(d)
                .map(w -> requestRepository.findByWorkflowOrderBySequenceOrderAsc(w).stream().map(this::requestRow)
                        .toList())
                .orElse(List.of());
        return new DocumentDetail(d.getId(), d.getDocumentCode(), d.getTitle(), d.getDocumentType().getName(),
                d.getSubjectName(), d.getSubjectIdentifier(), d.getSubjectIdentifierLabel(), d.getIssueDate(),
                d.getStatus(), d.getApiClient() == null ? d.getSubmittedBy() : d.getApiClient().getName(),
                d.getExternalReference(), d.getRequestedByUser(), d.getRequestedByUnit(), d.getCreatedAt(),
                d.getSignedAt(), d.getRevokedAt(), d.getRevokedBy(), d.getRevocationReason(),
                "https://" + properties.hosts().verify() + "/d/" + d.getVerificationToken(), d.getSignedSha256(),
                requests,
                webhookRepository.findByDocumentIdOrderByCreatedAtAsc(id).stream().map(this::webhookRow).toList(),
                mailRepository.findByDocumentIdOrderByCreatedAtAsc(id).stream().map(this::mailRow).toList(),
                auditRows(auditRepository.findByEntityTypeAndEntityIdOrderByCreatedAtDesc("Document", id)));
    }

    private RequestRow requestRow(SigningRequest r) {
        Signer s = r.getSigner();
        return new RequestRow(r.getSequenceOrder(), s.getUsername(), s.getDisplayName(), s.roleLabel(),
                r.getStatus(), r.getSignedAt(), r.getRejectionReason());
    }

    // ---------------------------------------------------------------- audit log

    public record AuditRow(Instant createdAt, String entityType, UUID entityId, String action, String actor,
                           String details, String ipAddress) {
    }

    public record AuditFilter(LocalDate from, LocalDate to, String actor, String action) {
    }

    public record AuditPage(List<AuditRow> rows, int page, int totalPages, long total) {
    }

    public AuditPage audit(AuditFilter filter, int page) {
        Page<AuditEntry> result = auditRepository.findAll(auditSpec(filter),
                PageRequest.of(page, PAGE_SIZE * 2, Sort.by(Sort.Direction.DESC, "createdAt")));
        return new AuditPage(auditRows(result.getContent()), page, result.getTotalPages(), result.getTotalElements());
    }

    /** Every entry matching {@code filter}, oldest first, for the CSV export. */
    public List<AuditRow> auditExport(AuditFilter filter) {
        return auditRows(auditRepository.findAll(auditSpec(filter), Sort.by(Sort.Direction.ASC, "createdAt")));
    }

    private Specification<AuditEntry> auditSpec(AuditFilter f) {
        ZoneId zone = zone();
        return (root, q, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (f.from() != null) {
                p.add(cb.greaterThanOrEqualTo(root.get("createdAt"), f.from().atStartOfDay(zone).toInstant()));
            }
            if (f.to() != null) {
                p.add(cb.lessThan(root.get("createdAt"), f.to().plusDays(1).atStartOfDay(zone).toInstant()));
            }
            if (f.actor() != null && !f.actor().isBlank()) {
                p.add(cb.like(cb.lower(root.get("actor")), "%" + f.actor().trim().toLowerCase(Locale.ROOT) + "%"));
            }
            if (f.action() != null && !f.action().isBlank()) {
                p.add(cb.equal(root.get("action"), f.action().trim().toUpperCase(Locale.ROOT)));
            }
            return cb.and(p.toArray(Predicate[]::new));
        };
    }

    private List<AuditRow> auditRows(List<AuditEntry> entries) {
        return entries.stream().map(e -> new AuditRow(e.getCreatedAt(), e.getEntityType(), e.getEntityId(),
                e.getAction(), e.getActor(), details(e.getDetails()), e.getIpAddress())).toList();
    }

    private String details(Map<String, Object> details) {
        return details == null || details.isEmpty() ? "" : jsonMapper.writeValueAsString(details);
    }

    // ---------------------------------------------------------------- delivery

    public record MailRow(UUID id, MailMessage.Kind kind, String recipient, String subject, MailMessage.Status status,
                          int attempts, Instant createdAt, Instant sentAt, String lastError) {
    }

    public record WebhookRow(UUID id, String documentCode, UUID documentId, String client, String event, String url,
                             WebhookDelivery.Status status, int attempts, Instant createdAt, Instant deliveredAt,
                             String lastError) {
    }

    public List<MailRow> mails(MailMessage.Status status) {
        return mailRepository.findTop100ByStatusOrderByCreatedAtDesc(status).stream().map(this::mailRow).toList();
    }

    public List<WebhookRow> webhooks(WebhookDelivery.Status status) {
        return webhookRepository.findTop100ByStatusOrderByCreatedAtDesc(status).stream().map(this::webhookRow)
                .toList();
    }

    private MailRow mailRow(MailMessage m) {
        return new MailRow(m.getId(), m.getKind(), m.getRecipient(), m.getSubject(), m.getStatus(), m.getAttempts(),
                m.getCreatedAt(), m.getSentAt(), m.getLastError());
    }

    private WebhookRow webhookRow(WebhookDelivery w) {
        return new WebhookRow(w.getId(), w.getDocument().getDocumentCode(), w.getDocument().getId(),
                w.getApiClient().getName(), w.getEvent().name(), w.getUrl(), w.getStatus(), w.getAttempts(),
                w.getCreatedAt(), w.getDeliveredAt(), w.getLastError());
    }

    // ---------------------------------------------------------------- system

    /** Signs of life of one connected application, from the documents it sent and the notifications to it. */
    public record ClientHealth(UUID id, String name, boolean revoked, Instant lastDocumentAt, Instant lastDeliveredAt,
                               long failedDeliveries, long pendingDeliveries) {
    }

    public List<ClientHealth> clientHealth() {
        return apiClientRepository.findAllByOrderByNameAsc().stream().map(c -> new ClientHealth(c.getId(), c.getName(),
                c.isRevoked(), documentRepository.findTopByApiClientOrderByCreatedAtDesc(c)
                        .map(Document::getCreatedAt).orElse(null),
                webhookRepository.findTopByApiClientAndStatusOrderByDeliveredAtDesc(c, WebhookDelivery.Status.DELIVERED)
                        .map(WebhookDelivery::getDeliveredAt).orElse(null),
                webhookRepository.countByApiClientAndStatus(c, WebhookDelivery.Status.FAILED),
                webhookRepository.countByApiClientAndStatus(c, WebhookDelivery.Status.PENDING))).toList();
    }

    public record CertificateRow(UUID signerId, String signer, String displayName, String serial, Instant issuedAt,
                                 Instant expiresAt, boolean active, Instant revokedAt, String revocationReason) {
    }

    public record SystemStatus(boolean openBaoUp, Map<String, Object> openBaoDetails, String caSubject,
                               Instant caExpiresAt, Instant crlThisUpdate, Instant crlNextUpdate, int crlEntries,
                               String crlError, List<CertificateRow> certificates) {
    }

    public SystemStatus system() {
        Health health = openBaoHealth();
        boolean up = Status.UP.equals(health.getStatus());
        String caSubject = null;
        Instant caExpires = null;
        Instant thisUpdate = null;
        Instant nextUpdate = null;
        int entries = 0;
        String crlError = null;
        try {
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            X509Certificate ca = (X509Certificate) cf.generateCertificate(new ByteArrayInputStream(
                    openBaoPkiService.getCaCertificatePem().getBytes(StandardCharsets.US_ASCII)));
            caSubject = ca.getSubjectX500Principal().getName();
            caExpires = ca.getNotAfter().toInstant();
            X509CRL crl = (X509CRL) cf.generateCRL(new ByteArrayInputStream(
                    openBaoPkiService.getCrlPem().getBytes(StandardCharsets.US_ASCII)));
            thisUpdate = crl.getThisUpdate().toInstant();
            nextUpdate = crl.getNextUpdate() == null ? null : crl.getNextUpdate().toInstant();
            entries = crl.getRevokedCertificates() == null ? 0 : crl.getRevokedCertificates().size();
        } catch (CertificateException | CRLException | RuntimeException e) {
            crlError = e.getClass().getSimpleName() + ": " + e.getMessage();
        }
        return new SystemStatus(up, health.getDetails(), caSubject, caExpires, thisUpdate, nextUpdate, entries,
                crlError, certificateRepository.findAllByOrderByIssuedAtDesc().stream().map(this::certificateRow)
                        .toList());
    }

    private CertificateRow certificateRow(SignerCertificate c) {
        Signer s = c.getSigner();
        return new CertificateRow(s.getId(), s.getUsername(), s.getDisplayName(), c.getCertificateSerial(),
                c.getIssuedAt(), c.getExpiresAt(), c.isActive(), c.getRevokedAt(), c.getRevocationReason());
    }

    /** Down when OpenBao is sealed or unreachable; the system page shows the details. */
    private boolean openBaoUp() {
        try {
            return Status.UP.equals(openBaoHealth().getStatus());
        } catch (RuntimeException e) {
            return false;
        }
    }

    private Health openBaoHealth() {
        Health health = openBaoHealth.health();
        if (health == null) {
            throw new IllegalStateException("OpenBao health indicator returned no result");
        }
        return health;
    }

    private ZoneId zone() {
        return properties.institution().timeZone();
    }
}
