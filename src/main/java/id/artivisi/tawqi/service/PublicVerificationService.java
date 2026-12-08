package id.artivisi.tawqi.service;

import id.artivisi.tawqi.config.TawqiProperties;
import id.artivisi.tawqi.domain.Document;
import id.artivisi.tawqi.domain.DocumentStatus;
import id.artivisi.tawqi.domain.SigningRequest;
import id.artivisi.tawqi.domain.SigningRequestStatus;
import id.artivisi.tawqi.repository.DocumentRepository;
import id.artivisi.tawqi.repository.SigningWorkflowRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What the public verify page shows (docs/legal-and-usage.md, requirement 2): the fields a
 * verifier compares against paper, the signers, revocation, and a fresh cryptographic check
 * of the stored signed PDF. Only issued documents (SIGNED, REVOKED) are visible; a pending or
 * rejected document resolves exactly like an unknown token.
 */
@Service
public class PublicVerificationService {

    private static final Logger log = LoggerFactory.getLogger(PublicVerificationService.class);

    private final DocumentRepository documentRepository;
    private final SigningWorkflowRepository workflowRepository;
    private final StorageService storageService;
    private final VerificationService verificationService;
    private final TawqiProperties properties;

    public PublicVerificationService(DocumentRepository documentRepository,
                                     SigningWorkflowRepository workflowRepository, StorageService storageService,
                                     VerificationService verificationService, TawqiProperties properties) {
        this.documentRepository = documentRepository;
        this.workflowRepository = workflowRepository;
        this.storageService = storageService;
        this.verificationService = verificationService;
        this.properties = properties;
    }

    public record SignerView(String name, String role, Instant signedAt) {
    }

    public record DocumentView(
            String verificationToken,
            boolean revoked,
            String documentTypeName,
            String documentCode,
            String title,
            String subjectName,
            String subjectIdentifierLabel,
            String subjectIdentifier,
            LocalDate issueDate,
            List<SignerView> signers,
            Instant revokedAt,
            String revocationReason,
            boolean signatureValid) {
    }

    /** Result of checking an uploaded PDF; {@code document} is present when it is a stored signed PDF. */
    public record UploadCheck(VerificationResult result, Optional<DocumentView> document) {
    }

    @Transactional(readOnly = true)
    public Optional<DocumentView> byToken(String token) {
        if (token == null || !token.matches("[A-Za-z0-9_-]{22}")) {
            return Optional.empty();
        }
        return documentRepository.findByVerificationTokenAndDeletedAtIsNull(token)
                .filter(PublicVerificationService::issued)
                .map(this::view);
    }

    /** The signed PDF of an issued document, for the "view original" link. */
    @Transactional(readOnly = true)
    public Optional<SignedFile> signedPdf(String token) {
        if (token == null || !token.matches("[A-Za-z0-9_-]{22}")) {
            return Optional.empty();
        }
        return documentRepository.findByVerificationTokenAndDeletedAtIsNull(token)
                .filter(PublicVerificationService::issued)
                .map(d -> new SignedFile(d.getDocumentCode(), storageService.read(d.getSignedStoragePath())));
    }

    public record SignedFile(String documentCode, byte[] content) {
        /** Compares the content array by content; toString prints its length, not the bytes. */
        @Override
        public boolean equals(Object o) {
            return o instanceof SignedFile other
                    && Objects.equals(documentCode, other.documentCode)
                    && Arrays.equals(content, other.content);
        }

        @Override
        public int hashCode() {
            return 31 * Objects.hash(documentCode) + Arrays.hashCode(content);
        }

        @Override
        public String toString() {
            return "SignedFile["
                    + "documentCode=" + documentCode
                    + ", content=" + (content == null ? "null" : content.length + " bytes")
                    + "]";
        }
    }

    /** Verifies an uploaded PDF and, if it is byte-identical to a document issued here, returns that document. */
    @Transactional(readOnly = true)
    public UploadCheck checkUpload(byte[] pdf) {
        VerificationResult result = verificationService.verifyPdf(pdf);
        Optional<DocumentView> match = documentRepository.findBySignedSha256(Commands.sha256Hex(pdf))
                .filter(PublicVerificationService::issued)
                .map(this::view);
        return new UploadCheck(result, match);
    }

    public String institutionName() {
        return properties.institution().name();
    }

    private DocumentView view(Document doc) {
        List<SignerView> signers = workflowRepository.findByDocument(doc)
                .orElseThrow(() -> new IllegalStateException("No workflow for document " + doc.getDocumentCode()))
                .getSigningRequests().stream()
                .filter(r -> r.getStatus() == SigningRequestStatus.SIGNED)
                .sorted(Comparator.comparing(SigningRequest::getSignedAt))
                .map(r -> new SignerView(r.signerName(), r.signerTitle(), r.getSignedAt()))
                .toList();
        VerificationResult check = verificationService.verifyPdf(storageService.read(doc.getSignedStoragePath()));
        if (!check.valid()) {
            log.error("Stored signed PDF of {} fails verification: {}", doc.getDocumentCode(), check.problem());
        }
        return new DocumentView(doc.getVerificationToken(), doc.getStatus() == DocumentStatus.REVOKED,
                doc.getDocumentType().getName(), doc.getDocumentCode(), doc.getTitle(), doc.getSubjectName(),
                doc.getSubjectIdentifierLabel(), doc.getSubjectIdentifier(), doc.getIssueDate(), signers,
                doc.getRevokedAt(), doc.getRevocationReason(), check.valid());
    }

    private static boolean issued(Document d) {
        return d.getStatus() == DocumentStatus.SIGNED || d.getStatus() == DocumentStatus.REVOKED;
    }
}
