package id.artivisi.tawqi.api;

import id.artivisi.tawqi.api.ApiDtos.DocumentResponse;
import id.artivisi.tawqi.api.ApiDtos.SignerStatus;
import id.artivisi.tawqi.config.ApiKeyAuthenticationFilter.ApiClientPrincipal;
import id.artivisi.tawqi.domain.ApiClient;
import id.artivisi.tawqi.domain.Document;
import id.artivisi.tawqi.repository.ApiClientRepository;
import id.artivisi.tawqi.repository.DocumentRepository;
import id.artivisi.tawqi.repository.SignerRepository;
import id.artivisi.tawqi.repository.SigningWorkflowRepository;
import id.artivisi.tawqi.service.Commands;
import id.artivisi.tawqi.service.Exceptions.ConflictException;
import id.artivisi.tawqi.service.Exceptions.NotFoundException;
import id.artivisi.tawqi.service.Exceptions.NotPermittedException;
import id.artivisi.tawqi.service.QrCodeService;
import id.artivisi.tawqi.service.SigningService;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * API-key scope on top of {@link SigningService}: a client may use only its document types
 * and signers, and sees only the documents it submitted (others are 404).
 */
@Service
public class ApiDocumentService {

    private final SigningService signingService;
    private final ApiClientRepository apiClientRepository;
    private final DocumentRepository documentRepository;
    private final SignerRepository signerRepository;
    private final SigningWorkflowRepository workflowRepository;
    private final QrCodeService qrCodeService;

    public ApiDocumentService(SigningService signingService, ApiClientRepository apiClientRepository,
                              DocumentRepository documentRepository, SignerRepository signerRepository,
                              SigningWorkflowRepository workflowRepository, QrCodeService qrCodeService) {
        this.signingService = signingService;
        this.apiClientRepository = apiClientRepository;
        this.documentRepository = documentRepository;
        this.signerRepository = signerRepository;
        this.workflowRepository = workflowRepository;
        this.qrCodeService = qrCodeService;
    }

    public record Created(DocumentResponse document, boolean created) {
    }

    public record SignedPdf(DocumentResponse document, byte[] pdf, boolean created) {
        /** Compares the pdf array by content; toString prints its length, not the bytes. */
        @Override
        public boolean equals(Object o) {
            return o instanceof SignedPdf other
                    && Objects.equals(document, other.document)
                    && Arrays.equals(pdf, other.pdf)
                    && created == other.created;
        }

        @Override
        public int hashCode() {
            return 31 * Objects.hash(document, created) + Arrays.hashCode(pdf);
        }

        @Override
        public String toString() {
            return "SignedPdf["
                    + "document=" + document
                    + ", pdf=" + (pdf == null ? "null" : pdf.length + " bytes")
                    + ", created=" + created
                    + "]";
        }
    }

    @Transactional
    public Created submit(ApiClientPrincipal principal, Commands.Submit cmd, String ip) {
        ApiClient client = client(principal);
        requireOwnReference(client, cmd.externalReference());
        requireDocumentType(client, cmd.documentType());
        for (Commands.SignerAssignment a : cmd.signers()) {
            requireSigner(client, a.username());
        }
        SigningService.Submission s = signingService.submit(cmd, client, client.getName(), ip);
        return new Created(toResponse(s.document()), s.created());
    }

    @Transactional
    public SignedPdf signNow(ApiClientPrincipal principal, Commands.SignNow cmd, String ip) {
        ApiClient client = client(principal);
        requireOwnReference(client, cmd.externalReference());
        requireDocumentType(client, cmd.documentType());
        requireSigner(client, cmd.institutionalKey());
        SigningService.Submission s = signingService.signNow(cmd, client, ip);
        return new SignedPdf(toResponse(s.document()), signingService.signedPdf(s.document()), s.created());
    }

    @Transactional(readOnly = true)
    public DocumentResponse get(ApiClientPrincipal principal, UUID id) {
        return toResponse(owned(principal, id));
    }

    @Transactional(readOnly = true)
    public SignedPdf signedPdf(ApiClientPrincipal principal, UUID id) {
        Document doc = owned(principal, id);
        return new SignedPdf(toResponse(doc), signingService.signedPdf(doc), false);
    }

    @Transactional
    public DocumentResponse revoke(ApiClientPrincipal principal, UUID id, String reason, String ip) {
        Document doc = owned(principal, id);
        return toResponse(signingService.revoke(doc.getId(), reason, principal.name(), ip));
    }

    private ApiClient client(ApiClientPrincipal principal) {
        return apiClientRepository.findById(principal.id())
                .filter(c -> !c.isRevoked())
                .orElseThrow(() -> new NotPermittedException("API client " + principal.name() + " is revoked"));
    }

    private Document owned(ApiClientPrincipal principal, UUID id) {
        Document doc = signingService.document(id);
        if (doc.getApiClient() == null || !doc.getApiClient().getId().equals(principal.id())) {
            throw new NotFoundException("Document not found: " + id);
        }
        return doc;
    }

    /** A reference used by another client is a conflict, without revealing that document. */
    private void requireOwnReference(ApiClient client, String externalReference) {
        documentRepository.findByExternalReference(externalReference).ifPresent(d -> {
            if (d.getApiClient() == null || !d.getApiClient().getId().equals(client.getId())) {
                throw new ConflictException("externalReference " + externalReference + " is already in use");
            }
        });
    }

    private static void requireDocumentType(ApiClient client, String code) {
        if (!client.mayUseDocumentType(code)) {
            throw new NotPermittedException("API key " + client.getName() + " is not allowed document type " + code);
        }
    }

    private void requireSigner(ApiClient client, String username) {
        boolean allowed = signerRepository.findByUsernameAndDeletedAtIsNull(username)
                .map(s -> client.mayUseSigner(s.getId()))
                .orElse(false);
        if (!allowed) {
            throw new NotPermittedException("API key " + client.getName() + " is not allowed signer " + username);
        }
    }

    private DocumentResponse toResponse(Document doc) {
        List<SignerStatus> signers = workflowRepository.findByDocument(doc)
                .map(w -> w.getSigningRequests().stream()
                        .map(r -> new SignerStatus(r.getSigner().getUsername(), r.signerName(),
                                r.getHolder() == null ? null : r.getHolder().getNip(),
                                r.getHolder() == null ? null : r.getHolder().getNidn().orElse(null),
                                r.signerTitle(), r.getSequenceOrder(), r.getStatus(), r.getSignedAt(),
                                r.getRejectionKind(), r.getRejectionReason()))
                        .toList())
                .orElseThrow(() -> new IllegalStateException("No workflow for document " + doc.getDocumentCode()));
        return new DocumentResponse(doc.getId(), doc.getDocumentCode(), doc.getExternalReference(),
                doc.getDocumentType().getCode(), doc.getTitle(), doc.getStatus(), doc.getVerificationToken(),
                qrCodeService.verificationUrl(doc.getVerificationToken()), signers, doc.getCreatedAt(),
                doc.getSignedAt(), doc.getRevokedAt(), doc.getRevocationReason());
    }
}
