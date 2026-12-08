package id.artivisi.tawqi.service;

import id.artivisi.tawqi.domain.Document;
import id.artivisi.tawqi.domain.DocumentStatus;
import id.artivisi.tawqi.domain.PortalAccount;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.domain.SigningRequest;
import id.artivisi.tawqi.domain.SigningRequestStatus;
import id.artivisi.tawqi.domain.WorkflowType;
import id.artivisi.tawqi.repository.DocumentRepository;
import id.artivisi.tawqi.repository.SigningRequestRepository;
import id.artivisi.tawqi.service.Exceptions.NotFoundException;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read side of the signer portal, scoped to one portal account: the documents addressed to
 * any of the person's positions, and page previews. Every lookup goes through a signing
 * request of the account, so a document not addressed to the person is "not found".
 */
@Service
public class PortalDocumentService {

    /** Preview resolution; readable on a phone, small enough to load quickly. */
    private static final float PREVIEW_DPI = 110f;

    private final SigningRequestRepository requestRepository;
    private final DocumentRepository documentRepository;
    private final StorageService storageService;
    private final PortalAccountService accountService;

    public PortalDocumentService(SigningRequestRepository requestRepository, DocumentRepository documentRepository,
                                 StorageService storageService, PortalAccountService accountService) {
        this.requestRepository = requestRepository;
        this.documentRepository = documentRepository;
        this.storageService = storageService;
        this.accountService = accountService;
    }

    public enum Stage {
        /** The person can sign now. */
        YOUR_TURN,
        /** Sequential: an earlier signer has not signed yet. */
        WAITING_FOR_EARLIER,
        SIGNED_BY_YOU,
        REJECTED_BY_YOU,
        /** Another signer rejected, or the document was revoked, before this request was handled. */
        CLOSED
    }

    /** One request of the account as the portal shows it. Built inside the transaction. */
    public record Item(
            UUID documentId, String documentCode, String title, String documentTypeName,
            String subjectName, String subjectIdentifierLabel, String subjectIdentifier, LocalDate issueDate,
            String sentBy, Instant receivedAt, DocumentStatus documentStatus,
            String signerUsername, String signerDisplayName, String position,
            int sequenceOrder, Stage stage, Instant signedAt, String rejectionReason,
            WorkflowType workflow, List<OtherSigner> signers) {
    }

    /** Every signer of the document, in order. */
    public record OtherSigner(int sequenceOrder, String displayName, String position, SigningRequestStatus status,
                              Instant signedAt) {
    }

    @Transactional(readOnly = true)
    public List<Item> items(UUID accountId) {
        PortalAccount account = accountService.account(accountId);
        if (account.getHoldings().isEmpty()) {
            return List.of();
        }
        return requestRepository.findByHolderInOrderByCreatedAtDesc(account.getHoldings()).stream()
                .filter(r -> r.getWorkflow().getDocument().getDeletedAt() == null)
                .map(PortalDocumentService::toItem)
                .toList();
    }

    /** The account's request on {@code documentId}; with two positions on one document, the one due first. */
    @Transactional(readOnly = true)
    public Item item(UUID accountId, UUID documentId) {
        return items(accountId).stream()
                .filter(i -> i.documentId().equals(documentId))
                .min(Comparator.comparing(Item::stage).thenComparing(Item::sequenceOrder))
                .orElseThrow(() -> new NotFoundException("Document " + documentId + " is not addressed to this account"));
    }

    /** The PDF as it stands now: the latest signed version, or the original before any signature. */
    @Transactional(readOnly = true)
    public byte[] currentPdf(UUID accountId, UUID documentId) {
        item(accountId, documentId);
        Document doc = documentRepository.findById(documentId).orElseThrow();
        return storageService.read(doc.getSignedStoragePath() != null ? doc.getSignedStoragePath() : doc.getStoragePath());
    }

    @Transactional(readOnly = true)
    public int pageCount(UUID accountId, UUID documentId) {
        try (PDDocument pdf = Loader.loadPDF(currentPdf(accountId, documentId))) {
            return pdf.getNumberOfPages();
        } catch (IOException e) {
            throw new UncheckedIOException("Stored PDF unreadable: " + documentId, e);
        }
    }

    /** PNG of page {@code page} (1-based). */
    @Transactional(readOnly = true)
    public byte[] pagePng(UUID accountId, UUID documentId, int page) {
        try (PDDocument pdf = Loader.loadPDF(currentPdf(accountId, documentId))) {
            if (page < 1 || page > pdf.getNumberOfPages()) {
                throw new NotFoundException("Page " + page + " of document " + documentId);
            }
            BufferedImage image = new PDFRenderer(pdf).renderImageWithDPI(page - 1, PREVIEW_DPI, ImageType.RGB);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Preview of document " + documentId + " page " + page + " failed", e);
        }
    }

    private static Item toItem(SigningRequest r) {
        Document doc = r.getWorkflow().getDocument();
        Signer signer = r.getSigner();
        List<OtherSigner> signers = r.getWorkflow().getSigningRequests().stream()
                .sorted(Comparator.comparingInt(SigningRequest::getSequenceOrder))
                .map(o -> new OtherSigner(o.getSequenceOrder(), o.signerName(),
                        o.signerTitle(), o.getStatus(), o.getSignedAt()))
                .toList();
        String sentBy = doc.getApiClient() != null ? doc.getApiClient().getName() : doc.getSubmittedBy();
        return new Item(doc.getId(), doc.getDocumentCode(), doc.getTitle(), doc.getDocumentType().getName(),
                doc.getSubjectName(), doc.getSubjectIdentifierLabel(), doc.getSubjectIdentifier(), doc.getIssueDate(),
                sentBy, r.getCreatedAt(), doc.getStatus(), signer.getUsername(), r.signerName(),
                signer.getPosition(), r.getSequenceOrder(), stage(r, doc), r.getSignedAt(), r.getRejectionReason(),
                r.getWorkflow().getWorkflowType(), signers);
    }

    private static Stage stage(SigningRequest r, Document doc) {
        if (r.getStatus() == SigningRequestStatus.SIGNED) {
            return Stage.SIGNED_BY_YOU;
        }
        if (r.getStatus() == SigningRequestStatus.REJECTED) {
            return Stage.REJECTED_BY_YOU;
        }
        if (doc.getStatus() != DocumentStatus.PENDING) {
            return Stage.CLOSED;
        }
        if (r.getWorkflow().getWorkflowType() == WorkflowType.SEQUENTIAL) {
            boolean earlierOpen = r.getWorkflow().getSigningRequests().stream()
                    .anyMatch(o -> o.getSequenceOrder() < r.getSequenceOrder()
                            && o.getStatus() != SigningRequestStatus.SIGNED);
            if (earlierOpen) {
                return Stage.WAITING_FOR_EARLIER;
            }
        }
        return Stage.YOUR_TURN;
    }
}
