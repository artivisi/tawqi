package id.artivisi.tawqi.service;

import id.artivisi.tawqi.config.TawqiProperties;
import id.artivisi.tawqi.domain.ApiClient;
import id.artivisi.tawqi.domain.Document;
import id.artivisi.tawqi.domain.DocumentStatus;
import id.artivisi.tawqi.domain.RejectionKind;
import id.artivisi.tawqi.domain.DocumentType;
import id.artivisi.tawqi.domain.PositionHolder;
import id.artivisi.tawqi.domain.SignaturePlacement;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.domain.SignerCertificate;
import id.artivisi.tawqi.domain.SignerType;
import id.artivisi.tawqi.domain.SigningRequest;
import id.artivisi.tawqi.domain.SigningRequestStatus;
import id.artivisi.tawqi.domain.SigningWorkflow;
import id.artivisi.tawqi.domain.WorkflowType;
import id.artivisi.tawqi.repository.DocumentRepository;
import id.artivisi.tawqi.repository.DocumentTypeRepository;
import id.artivisi.tawqi.repository.PositionHolderRepository;
import id.artivisi.tawqi.repository.SignerCertificateRepository;
import id.artivisi.tawqi.repository.SignerRepository;
import id.artivisi.tawqi.repository.SigningRequestRepository;
import id.artivisi.tawqi.repository.SigningWorkflowRepository;
import id.artivisi.tawqi.service.Exceptions.ConflictException;
import id.artivisi.tawqi.service.Exceptions.InvalidRequestException;
import id.artivisi.tawqi.service.Exceptions.NotFoundException;
import id.artivisi.tawqi.service.Exceptions.NotPermittedException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Document lifecycle: submit (pattern A), sign/reject by a personal signer, unattended
 * sign-now by an institutional signer (pattern B), revoke.
 * Authorisation of the caller (API key scope) is checked by the caller of this service;
 * signer type and signer allow-lists are checked here.
 */
@Service
public class SigningService {

    private static final Logger log = LoggerFactory.getLogger(SigningService.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final DocumentRepository documentRepository;
    private final DocumentTypeRepository documentTypeRepository;
    private final SignerRepository signerRepository;
    private final SignerCertificateRepository signerCertificateRepository;
    private final PositionHolderRepository positionHolderRepository;
    private final SigningRequestRepository signingRequestRepository;
    private final SigningWorkflowRepository signingWorkflowRepository;
    private final PdfSignerService pdfSignerService;
    private final QrCodeService qrCodeService;
    private final StorageService storageService;
    private final AuditService auditService;
    private final ApplicationEventPublisher events;
    private final TawqiProperties properties;

    public SigningService(DocumentRepository documentRepository,
                          DocumentTypeRepository documentTypeRepository,
                          SignerRepository signerRepository,
                          SignerCertificateRepository signerCertificateRepository,
                          PositionHolderRepository positionHolderRepository,
                          SigningRequestRepository signingRequestRepository,
                          SigningWorkflowRepository signingWorkflowRepository,
                          PdfSignerService pdfSignerService,
                          QrCodeService qrCodeService,
                          StorageService storageService,
                          AuditService auditService,
                          ApplicationEventPublisher events,
                          TawqiProperties properties) {
        this.documentRepository = documentRepository;
        this.documentTypeRepository = documentTypeRepository;
        this.signerRepository = signerRepository;
        this.signerCertificateRepository = signerCertificateRepository;
        this.positionHolderRepository = positionHolderRepository;
        this.signingRequestRepository = signingRequestRepository;
        this.signingWorkflowRepository = signingWorkflowRepository;
        this.pdfSignerService = pdfSignerService;
        this.qrCodeService = qrCodeService;
        this.storageService = storageService;
        this.auditService = auditService;
        this.events = events;
        this.properties = properties;
    }

    /** Result of an idempotent submission: {@code created} is false when externalReference already existed. */
    public record Submission(Document document, boolean created) {
    }

    // ---------------------------------------------------------------- submit (pattern A)

    /**
     * @param apiClient submitting application, or null for a portal upload
     */
    @Transactional
    public Submission submit(Commands.Submit cmd, ApiClient apiClient, String actor, String ipAddress) {
        String hash = cmd.submissionHash();
        var existing = existingSubmission(cmd.externalReference(), hash);
        if (existing != null) {
            return existing;
        }

        DocumentType type = documentType(cmd.documentType());
        validateSubject(cmd.subject());
        validateWorkflow(cmd.workflow(), cmd.signers().size());
        // The API requires a callback; a caller of the service may submit without one (no webhooks).
        if (cmd.callbackUrl() != null && !cmd.callbackUrl().startsWith("https://")
                && !properties.webhook().allowHttpCallbacks()) {
            throw new InvalidRequestException("callbackUrl", "must be an https URL");
        }

        Set<String> seen = new HashSet<>();
        for (int i = 0; i < cmd.signers().size(); i++) {
            String field = "signers[" + i + "]";
            Commands.SignerAssignment a = cmd.signers().get(i);
            if (!seen.add(a.username())) {
                throw new InvalidRequestException(field + ".username", "signer listed twice: " + a.username());
            }
            Signer signer = signerByUsername(a.username(), field + ".username");
            if (signer.getType() != SignerType.PERSONAL) {
                throw new InvalidRequestException(field + ".username",
                        a.username() + " is an institutional signer; use POST /documents/sign-now");
            }
            requireAllowed(signer, type);
            holderCertificate(currentHolder(signer, a.acting(), field));
        }
        validatePdf(cmd.pdf(), cmd.signers().stream().map(Commands.SignerAssignment::placement).toList(),
                "signers[].signaturePlacement");

        Document doc = newDocument(cmd.externalReference(), hash, type, cmd.title(), cmd.subject(),
                cmd.issueDate(), cmd.originalFilename(), cmd.pdf(), actor);
        doc.setStatus(DocumentStatus.PENDING);
        doc.setCallbackUrl(cmd.callbackUrl());
        doc.setApiClient(apiClient);
        documentRepository.save(doc);

        SigningWorkflow workflow = newWorkflow(doc, cmd.workflow(), actor);
        for (int i = 0; i < cmd.signers().size(); i++) {
            Commands.SignerAssignment a = cmd.signers().get(i);
            Signer signer = signerByUsername(a.username(), "signers[" + i + "].username");
            SigningRequest request = newRequest(workflow, signer, i + 1, a.placement(), actor);
            request.setHolder(currentHolder(signer, a.acting(), "signers[" + i + "]"));
            workflow.getSigningRequests().add(request);
        }
        SigningWorkflow savedWorkflow = signingWorkflowRepository.save(workflow);
        // SINGLE has one request and SEQUENTIAL starts with the first; ANY_ORDER asks everyone now.
        savedWorkflow.getSigningRequests().stream()
                .filter(r -> cmd.workflow() == WorkflowType.ANY_ORDER || r.getSequenceOrder() == 1)
                .forEach(r -> events.publishEvent(new SignatureRequested(r.getId())));

        audit(doc, "SUBMITTED", actor, ipAddress, Map.of(
                "externalReference", doc.getExternalReference(),
                "documentType", type.getCode(),
                "signers", cmd.signers().stream().map(Commands.SignerAssignment::username).toList(),
                "originalSha256", Commands.sha256Hex(cmd.pdf())));
        log.info("Document submitted: {} ({}) by {}", doc.getDocumentCode(), doc.getExternalReference(), actor);
        return new Submission(doc, true);
    }

    // ---------------------------------------------------------------- sign / reject (personal)

    /**
     * The statement the official ticks before signing (portal sign form). Recorded verbatim in
     * each {@code SIGNED} audit entry with the hash of the PDF shown, as evidence of approval
     * (UU ITE Pasal 11 ayat 1 huruf f).
     */
    public static final String READ_STATEMENT = "Saya sudah membaca seluruh isi dokumen ini dan menyetujuinya.";

    /**
     * Signs the request addressed to position {@code signerUsername}, as the holder bound to it
     * at submission. The caller has verified that holder's session and TOTP, and that the holder
     * ticked {@code statement}, which must be {@link #READ_STATEMENT}.
     */
    @Transactional
    public Document sign(UUID documentId, String signerUsername, String statement, String ipAddress) {
        if (!READ_STATEMENT.equals(statement)) {
            throw new IllegalArgumentException("Signing needs the read-and-approve statement, got: " + statement);
        }
        Document doc = lockedDocument(documentId);
        requireStatus(doc, DocumentStatus.PENDING);
        Signer signer = signerByUsername(signerUsername, "signer");
        SigningWorkflow workflow = workflow(doc);
        SigningRequest request = pendingRequest(workflow, signer, doc);

        if (workflow.getWorkflowType() == WorkflowType.SEQUENTIAL) {
            for (SigningRequest r : workflow.getSigningRequests()) {
                if (r.getSequenceOrder() < request.getSequenceOrder() && r.getStatus() != SigningRequestStatus.SIGNED) {
                    throw new ConflictException("Document " + doc.getDocumentCode()
                            + " waits for an earlier signer: " + r.getSigner().getUsername());
                }
            }
        }
        requireAllowed(signer, doc.getDocumentType());
        PositionHolder holder = request.getHolder();
        requireCurrent(holder);

        boolean first = workflow.getSigningRequests().stream().noneMatch(r -> r.getStatus() == SigningRequestStatus.SIGNED);
        byte[] input = storageService.read(doc.getSignedStoragePath() != null
                ? doc.getSignedStoragePath() : doc.getStoragePath());
        Instant now = Instant.now();
        byte[] signed = signPdf(input, signer, holder, doc, request.getPlacement(), first, now);

        String fileName = "signed-" + request.getSequenceOrder() + ".pdf";
        doc.setSigned(storageService.store(doc.getDocumentCode(), fileName, signed), Commands.sha256Hex(signed));
        request.markSigned(now, holder.getDisplayName(), holder.getPosition(), holder.getPortalAccount().getEmail());

        boolean allSigned = workflow.getSigningRequests().stream()
                .allMatch(r -> r.getStatus() == SigningRequestStatus.SIGNED);
        if (allSigned) {
            doc.setStatus(DocumentStatus.SIGNED);
            doc.setSignedAt(now);
        }
        doc.setUpdatedBy(signer.getUsername());

        audit(doc, "SIGNED", holder.getPortalAccount().getEmail(), ipAddress, Map.of(
                "signer", signer.getUsername(),
                "holder", holder.getId().toString(),
                "sequenceOrder", request.getSequenceOrder(),
                "inputSha256", Commands.sha256Hex(input),
                "signedSha256", Commands.sha256Hex(signed),
                "statement", statement));
        events.publishEvent(new SignatureMade(request.getId(), ipAddress));
        if (allSigned) {
            events.publishEvent(new DocumentEvent(doc.getId(), DocumentStatus.SIGNED, now, null, null));
        } else if (workflow.getWorkflowType() == WorkflowType.SEQUENTIAL) {
            workflow.getSigningRequests().stream()
                    .filter(r -> r.getSequenceOrder() == request.getSequenceOrder() + 1)
                    .findFirst()
                    .ifPresent(next -> events.publishEvent(new SignatureRequested(next.getId())));
        }
        log.info("Document {} signed by {}", doc.getDocumentCode(), signer.getUsername());
        return doc;
    }

    @Transactional
    public Document reject(UUID documentId, String signerUsername, String reason, String ipAddress) {
        requireText(reason, "reason");
        Document doc = lockedDocument(documentId);
        requireStatus(doc, DocumentStatus.PENDING);
        Signer signer = signerByUsername(signerUsername, "signer");
        SigningRequest request = pendingRequest(workflow(doc), signer, doc);
        String actor = request.getHolder().getPortalAccount().getEmail();

        request.reject(RejectionKind.SIGNER_REJECTED, reason, actor);
        doc.setStatus(DocumentStatus.REJECTED);
        doc.setUpdatedBy(actor);

        Instant now = Instant.now();
        audit(doc, "REJECTED", actor, ipAddress, Map.of("signer", signer.getUsername(),
                "holder", request.getHolder().getId().toString(), "reason", reason));
        events.publishEvent(new DocumentEvent(doc.getId(), DocumentStatus.REJECTED, now, reason,
                RejectionKind.SIGNER_REJECTED));
        // The reason is free text from the signer; it is in the audit entry, not the log.
        log.info("Document {} rejected by {}", doc.getDocumentCode(), signer.getUsername());
        return doc;
    }

    /**
     * Rejects every document waiting for {@code holder} (holding ended, or its term over): the
     * application receives a REJECTED webhook with {@code kind} and {@code reason} and
     * resubmits; the position then routes to its next holder. Returns the number of documents
     * rejected.
     */
    @Transactional
    public int rejectWaitingFor(PositionHolder holder, RejectionKind kind, String reason, String actor) {
        if (kind == RejectionKind.SIGNER_REJECTED) {
            throw new IllegalArgumentException("A holder's departure is HOLDER_ENDED or TERM_ENDED, not " + kind);
        }
        int rejected = 0;
        for (SigningRequest request : signingRequestRepository.findByHolderAndStatus(holder,
                SigningRequestStatus.PENDING)) {
            Document doc = request.getWorkflow().getDocument();
            if (doc.getStatus() != DocumentStatus.PENDING) {
                continue;
            }
            request.reject(kind, reason, actor);
            doc.setStatus(DocumentStatus.REJECTED);
            doc.setUpdatedBy(actor);
            Instant now = Instant.now();
            audit(doc, "REJECTED_HOLDER_GONE", actor, null, Map.of("signer", holder.getSigner().getUsername(),
                    "holder", holder.getId().toString(), "kind", kind.name(), "reason", reason));
            events.publishEvent(new DocumentEvent(doc.getId(), DocumentStatus.REJECTED, now, reason, kind));
            rejected++;
        }
        if (rejected > 0) {
            log.info("Rejected {} document(s) waiting for holder {} of {}: {}", rejected, holder.getId(),
                    LogText.clean(holder.getSigner().getUsername()), LogText.clean(reason));
        }
        return rejected;
    }

    // ---------------------------------------------------------------- sign-now (pattern B)

    @Transactional
    public Submission signNow(Commands.SignNow cmd, ApiClient apiClient, String ipAddress) {
        String actor = apiClient.getName();
        String hash = cmd.submissionHash();
        var existing = existingSubmission(cmd.externalReference(), hash);
        if (existing != null) {
            if (existing.document().getStatus() != DocumentStatus.SIGNED) {
                throw new ConflictException("externalReference " + cmd.externalReference()
                        + " belongs to a document with status " + existing.document().getStatus());
            }
            return existing;
        }

        DocumentType type = documentType(cmd.documentType());
        validateSubject(cmd.subject());
        requireText(cmd.requestedBy().user(), "requestedBy.user");
        Signer signer = signerByUsername(cmd.institutionalKey(), "institutionalKey");
        if (signer.getType() != SignerType.INSTITUTIONAL) {
            throw new InvalidRequestException("institutionalKey",
                    cmd.institutionalKey() + " is not an institutional signer");
        }
        requireAllowed(signer, type);
        validatePdf(cmd.pdf(), List.of(cmd.placement()), "signaturePlacement");

        Document doc = newDocument(cmd.externalReference(), hash, type, cmd.title(), cmd.subject(),
                cmd.issueDate(), cmd.originalFilename(), cmd.pdf(), actor);
        doc.setRequestedBy(cmd.requestedBy().user(), cmd.requestedBy().unit());
        doc.setApiClient(apiClient);

        Instant now = Instant.now();
        // Sign before the document row is written: a OpenBao failure leaves no document record.
        byte[] signed = signPdf(cmd.pdf(), signer, null, doc, cmd.placement(), true, now);
        doc.setSigned(storageService.store(doc.getDocumentCode(), "signed-1.pdf", signed), Commands.sha256Hex(signed));
        doc.setStatus(DocumentStatus.SIGNED);
        doc.setSignedAt(now);
        documentRepository.save(doc);

        SigningWorkflow workflow = newWorkflow(doc, WorkflowType.SINGLE, actor);
        SigningRequest request = newRequest(workflow, signer, 1, cmd.placement(), actor);
        request.markSigned(now, signer.getDisplayName(), signer.roleLabel(), actor);
        workflow.getSigningRequests().add(request);
        signingWorkflowRepository.save(workflow);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("externalReference", doc.getExternalReference());
        details.put("documentType", type.getCode());
        details.put("institutionalKey", signer.getUsername());
        details.put("requestedByUser", cmd.requestedBy().user());
        if (cmd.requestedBy().unit() != null) {
            details.put("requestedByUnit", cmd.requestedBy().unit());
        }
        details.put("originalSha256", Commands.sha256Hex(cmd.pdf()));
        details.put("signedSha256", Commands.sha256Hex(signed));
        audit(doc, "SIGNED_UNATTENDED", actor, ipAddress, details);
        log.info("Document {} signed unattended with {} for {} by {}", doc.getDocumentCode(),
                signer.getUsername(), cmd.requestedBy().user(), actor);
        return new Submission(doc, true);
    }

    // ---------------------------------------------------------------- revoke

    @Transactional
    public Document revoke(UUID documentId, String reason, String actor, String ipAddress) {
        requireText(reason, "reason");
        Document doc = document(documentId);
        requireStatus(doc, DocumentStatus.SIGNED);
        Instant now = Instant.now();
        doc.revoke(reason, actor, now);
        audit(doc, "REVOKED", actor, ipAddress, Map.of("reason", reason));
        events.publishEvent(new DocumentEvent(doc.getId(), DocumentStatus.REVOKED, now, reason, null));
        log.info("Document {} revoked by {}: {}", doc.getDocumentCode(), LogText.clean(actor), LogText.clean(reason));
        return doc;
    }

    // ---------------------------------------------------------------- reads

    @Transactional(readOnly = true)
    private Document lockedDocument(UUID documentId) {
        return documentRepository.findForUpdate(documentId)
                .orElseThrow(() -> new NotFoundException("Document not found: " + documentId));
    }

    public Document document(UUID documentId) {
        return documentRepository.findById(documentId)
                .filter(d -> d.getDeletedAt() == null)
                .orElseThrow(() -> new NotFoundException("Document not found: " + documentId));
    }

    @Transactional(readOnly = true)
    public byte[] signedPdf(Document doc) {
        if (doc.getStatus() != DocumentStatus.SIGNED && doc.getStatus() != DocumentStatus.REVOKED) {
            throw new ConflictException("Document " + doc.getDocumentCode() + " is " + doc.getStatus() + ", not signed");
        }
        return storageService.read(doc.getSignedStoragePath());
    }

    // ---------------------------------------------------------------- internals

    private Submission existingSubmission(String externalReference, String hash) {
        return documentRepository.findByExternalReference(externalReference)
                .map(d -> {
                    if (!MessageDigest.isEqual(d.getSubmissionHash().getBytes(StandardCharsets.US_ASCII),
                            hash.getBytes(StandardCharsets.US_ASCII))) {
                        throw new ConflictException("externalReference " + externalReference
                                + " already exists with different content");
                    }
                    return new Submission(d, false);
                })
                .orElse(null);
    }

    /** {@code holder}: the position holder signing; null for an institutional key. */
    private byte[] signPdf(byte[] input, Signer signer, PositionHolder holder, Document doc,
                           SignaturePlacement placement, boolean withQr, Instant signingTime) {
        SignerCertificate cert = holder != null ? holderCertificate(holder) : institutionalCertificate(signer);
        if (!signingTime.isBefore(cert.getExpiresAt())) {
            throw new NotPermittedException("Certificate " + cert.getCertificateSerial() + " of signer "
                    + signer.getUsername() + " expired at " + cert.getExpiresAt());
        }
        X509Certificate x509 = PdfSignerService.parseCertificatePem(cert.getCertificatePem());
        List<X509Certificate> chain = PdfSignerService.parseCertificateChainPem(cert.getIssuingCaPem());
        VisibleSignature visible = new VisibleSignature(
                placement,
                withQr ? qrCodeService.verificationUrl(doc.getVerificationToken()) : null,
                holder != null ? holder.getDisplayName() : signer.getDisplayName(),
                holder != null ? holder.getPosition() : signer.roleLabel(),
                properties.institution().name(),
                doc.getDocumentCode());
        Calendar cal = new GregorianCalendar(TimeZone.getTimeZone(ZoneOffset.UTC));
        cal.setTimeInMillis(signingTime.toEpochMilli());
        return pdfSignerService.signPdf(input, x509, chain, cert.getTransitKeyName(), visible, cal);
    }

    private Document newDocument(String externalReference, String hash, DocumentType type, String title,
                                 Commands.Subject subject, LocalDate issueDate, String filename,
                                 byte[] pdf, String actor) {
        requireText(externalReference, "externalReference");
        requireText(title, "title");
        if (issueDate == null) {
            throw new InvalidRequestException("issueDate", "is required");
        }
        Document doc = new Document();
        doc.setDocumentCode(nextDocumentCode());
        doc.setVerificationToken(newVerificationToken());
        doc.setExternalReference(externalReference);
        doc.setSubmissionHash(hash);
        doc.setDocumentType(type);
        doc.setTitle(title);
        doc.setSubject(subject.name(), subject.identifier(), subject.identifierLabel());
        doc.setIssueDate(issueDate);
        doc.setOriginalFilename(filename);
        doc.setStoragePath(storageService.store(doc.getDocumentCode(), "original.pdf", pdf));
        doc.setSubmittedBy(actor);
        doc.setCreatedBy(actor);
        doc.setUpdatedBy(actor);
        return doc;
    }

    private SigningWorkflow newWorkflow(Document doc, WorkflowType type, String actor) {
        SigningWorkflow workflow = new SigningWorkflow();
        workflow.setDocument(doc);
        workflow.setWorkflowType(type);
        workflow.setCreatedBy(actor);
        workflow.setUpdatedBy(actor);
        return workflow;
    }

    private SigningRequest newRequest(SigningWorkflow workflow, Signer signer, int order,
                                      SignaturePlacement placement, String actor) {
        SigningRequest r = new SigningRequest();
        r.setWorkflow(workflow);
        r.setSigner(signer);
        r.setSequenceOrder(order);
        r.setPlacement(placement);
        r.setStatus(SigningRequestStatus.PENDING);
        r.setCreatedBy(actor);
        r.setUpdatedBy(actor);
        return r;
    }

    /** {prefix}-{year}-{sequence}, e.g. STMIK-2026-00123. Printed on the document; not used for public lookup. */
    String nextDocumentCode() {
        long seq = documentRepository.getNextDocumentCodeSequence();
        int year = LocalDate.now(ZoneOffset.UTC).getYear();
        return String.format("%s-%d-%05d", properties.signing().documentCodePrefix(), year, seq);
    }

    /** 128-bit random, URL-safe Base64 without padding (22 characters). */
    static String newVerificationToken() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private DocumentType documentType(String code) {
        requireText(code, "documentType");
        return documentTypeRepository.findById(code)
                .orElseThrow(() -> new InvalidRequestException("documentType", "unknown document type " + code));
    }

    private Signer signerByUsername(String username, String field) {
        requireText(username, field);
        return signerRepository.findByUsernameAndDeletedAtIsNull(username)
                .orElseThrow(() -> new InvalidRequestException(field, "unknown signer " + username));
    }

    /**
     * The holder of {@code position} in term today (institution's date): the one of kind
     * {@code acting} (Plh or definitive), or, when {@code acting} is null, the only one in term.
     */
    private PositionHolder currentHolder(Signer position, Boolean acting, String field) {
        LocalDate today = LocalDate.now(properties.institution().timeZone());
        if (acting != null) {
            return positionHolderRepository.findCurrent(position, today, acting)
                    .orElseThrow(() -> new NotPermittedException("Position " + position.getUsername() + " ("
                            + position.getPosition() + ") has no " + (acting ? "acting (Plh)" : "definitive")
                            + " holder in term on " + today + " (" + field + ".acting)"));
        }
        List<PositionHolder> current = positionHolderRepository.findAllCurrent(position, today);
        if (current.isEmpty()) {
            throw new NotPermittedException("Position " + position.getUsername() + " (" + position.getPosition()
                    + ") has no holder in term on " + today + " (" + field + ".username)");
        }
        if (current.size() > 1) {
            throw new InvalidRequestException(field + ".acting", "position " + position.getUsername()
                    + " has a definitive and an acting (Plh) holder in term on " + today
                    + "; say which one signs: true for the Plh, false for the definitive holder");
        }
        return current.get(0);
    }

    private SignerCertificate holderCertificate(PositionHolder holder) {
        return signerCertificateRepository.findByHolderAndActiveTrue(holder)
                .orElseThrow(() -> new NotPermittedException("Position " + holder.getSigner().getUsername() + ": "
                        + holder.getDisplayName() + " has not activated their Tawqi signature, or the "
                        + "certificate was revoked: no active certificate"));
    }

    private SignerCertificate institutionalCertificate(Signer signer) {
        return signerCertificateRepository.findBySignerAndHolderIsNullAndActiveTrue(signer)
                .orElseThrow(() -> new NotPermittedException("Institutional key " + signer.getUsername()
                        + " has no active certificate"));
    }

    private static void requireAllowed(Signer signer, DocumentType type) {
        if (!signer.isAllowedToSign(type.getCode())) {
            throw new NotPermittedException("Signer " + signer.getUsername()
                    + " is not allowed to sign document type " + type.getCode());
        }
    }

    /** The holder is not ended and in the term of the SK, by the institution's date. */
    private void requireCurrent(PositionHolder holder) {
        if (!holder.isCurrent(LocalDate.now(properties.institution().timeZone()))) {
            throw new NotPermittedException(holder.getDisplayName() + " no longer holds position "
                    + holder.getSigner().getUsername() + " (term " + holder.getTermStart() + " to "
                    + holder.getTermEnd() + (holder.isEnded() ? ", ended " + holder.getEndedAt() : "") + ")");
        }
    }

    private SigningWorkflow workflow(Document doc) {
        return signingWorkflowRepository.findByDocument(doc)
                .orElseThrow(() -> new IllegalStateException("No workflow for document " + doc.getDocumentCode()));
    }

    private static SigningRequest pendingRequest(SigningWorkflow workflow, Signer signer, Document doc) {
        SigningRequest request = workflow.getSigningRequests().stream()
                .filter(r -> r.getSigner().getId().equals(signer.getId()))
                .findFirst()
                .orElseThrow(() -> new NotPermittedException(
                        signer.getUsername() + " is not a signer of document " + doc.getDocumentCode()));
        if (request.getStatus() != SigningRequestStatus.PENDING) {
            throw new ConflictException(signer.getUsername() + " has already acted on document "
                    + doc.getDocumentCode() + " (" + request.getStatus() + ")");
        }
        return request;
    }

    private static void requireStatus(Document doc, DocumentStatus expected) {
        if (doc.getStatus() != expected) {
            throw new ConflictException("Document " + doc.getDocumentCode() + " is " + doc.getStatus()
                    + ", expected " + expected);
        }
    }

    private static void validateWorkflow(WorkflowType workflow, int signerCount) {
        if (workflow == null) {
            throw new InvalidRequestException("workflow", "is required");
        }
        if (workflow == WorkflowType.SINGLE && signerCount != 1) {
            throw new InvalidRequestException("signers", "SINGLE workflow takes exactly one signer, got " + signerCount);
        }
        if (workflow != WorkflowType.SINGLE && signerCount < 2) {
            throw new InvalidRequestException("signers", workflow + " workflow takes two or more signers");
        }
    }

    private static void validateSubject(Commands.Subject subject) {
        if (subject == null) {
            throw new InvalidRequestException("subject", "is required");
        }
        requireText(subject.name(), "subject.name");
        if ((subject.identifier() == null) != (subject.identifierLabel() == null)) {
            throw new InvalidRequestException("subject", "identifier and identifierLabel go together");
        }
    }

    /** The upload is a readable, unencrypted PDF and every placement fits its page. */
    private static void validatePdf(byte[] pdf, List<SignaturePlacement> placements, String field) {
        if (pdf == null || pdf.length == 0) {
            throw new InvalidRequestException("file", "is required");
        }
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            if (doc.isEncrypted()) {
                throw new InvalidRequestException("file", "encrypted PDFs are not accepted");
            }
            for (SignaturePlacement p : placements) {
                if (p == null) {
                    throw new InvalidRequestException(field, "is required");
                }
                int index;
                try {
                    index = p.pageIndex(doc.getNumberOfPages());
                } catch (IllegalArgumentException e) {
                    throw new InvalidRequestException(field + ".page", e.getMessage());
                }
                PDRectangle box = doc.getPage(index).getMediaBox();
                if (p.width() <= 0 || p.height() <= 0 || p.x() < 0 || p.y() < 0
                        || p.x() + p.width() > box.getWidth() || p.y() + p.height() > box.getHeight()) {
                    throw new InvalidRequestException(field, "box " + p + " does not fit page "
                            + (index + 1) + " (" + box.getWidth() + " x " + box.getHeight() + " pt)");
                }
            }
        } catch (IOException e) {
            throw new InvalidRequestException("file", "not a readable PDF: " + e.getMessage());
        }
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new InvalidRequestException(field, "is required");
        }
    }

    private void audit(Document doc, String action, String actor, String ipAddress, Map<String, Object> details) {
        auditService.log("Document", doc.getId(), action, actor, details, ipAddress);
    }
}
