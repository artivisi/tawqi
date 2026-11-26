package id.artivisi.tawqi.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "documents")
public class Document extends BaseAuditableEntity {

    @Column(name = "document_code", nullable = false, unique = true)
    private String documentCode;

    @Column(name = "title", nullable = false)
    private String title;

    @Column(name = "description")
    private String description;

    @Column(name = "original_filename", nullable = false)
    private String originalFilename;

    @Column(name = "storage_path", nullable = false)
    private String storagePath;

    @Column(name = "signed_storage_path")
    private String signedStoragePath;

    @Column(name = "signed_sha256")
    private String signedSha256;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private DocumentStatus status;

    @Column(name = "submitted_by")
    private String submittedBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "batch_id")
    private Batch batch;

    @OneToOne(mappedBy = "document", fetch = FetchType.LAZY)
    private SigningWorkflow signingWorkflow;

    @Column(name = "verification_token", nullable = false, unique = true, updatable = false)
    private String verificationToken;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "document_type_code", nullable = false, updatable = false)
    private DocumentType documentType;

    @Column(name = "external_reference", nullable = false, unique = true, updatable = false)
    private String externalReference;

    /** SHA-256 over the submitted PDF and metadata; detects a reused externalReference with different content. */
    @Column(name = "submission_hash", nullable = false, updatable = false)
    private String submissionHash;

    @Column(name = "subject_name", nullable = false)
    private String subjectName;

    @Column(name = "subject_identifier")
    private String subjectIdentifier;

    @Column(name = "subject_identifier_label")
    private String subjectIdentifierLabel;

    @Column(name = "issue_date", nullable = false)
    private LocalDate issueDate;

    @Column(name = "callback_url")
    private String callbackUrl;

    /** Application that submitted the document; null for portal uploads. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "api_client_id", updatable = false)
    private ApiClient apiClient;

    @Column(name = "requested_by_user")
    private String requestedByUser;

    @Column(name = "requested_by_unit")
    private String requestedByUnit;

    @Column(name = "signed_at")
    private Instant signedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "revocation_reason")
    private String revocationReason;

    @Column(name = "revoked_by")
    private String revokedBy;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    public String getDocumentCode() {
        return documentCode;
    }

    public void setDocumentCode(String documentCode) {
        this.documentCode = documentCode;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getOriginalFilename() {
        return originalFilename;
    }

    public void setOriginalFilename(String originalFilename) {
        this.originalFilename = originalFilename;
    }

    public String getStoragePath() {
        return storagePath;
    }

    public void setStoragePath(String storagePath) {
        this.storagePath = storagePath;
    }

    public String getSignedStoragePath() {
        return signedStoragePath;
    }

    public String getSignedSha256() {
        return signedSha256;
    }

    /** Sets the current signed PDF and its SHA-256 together. */
    public void setSigned(String storagePath, String sha256) {
        this.signedStoragePath = storagePath;
        this.signedSha256 = sha256;
    }

    public DocumentStatus getStatus() {
        return status;
    }

    public void setStatus(DocumentStatus status) {
        this.status = status;
    }

    public String getSubmittedBy() {
        return submittedBy;
    }

    public void setSubmittedBy(String submittedBy) {
        this.submittedBy = submittedBy;
    }

    public Batch getBatch() {
        return batch;
    }

    public void setBatch(Batch batch) {
        this.batch = batch;
    }

    public SigningWorkflow getSigningWorkflow() {
        return signingWorkflow;
    }

    public void setSigningWorkflow(SigningWorkflow signingWorkflow) {
        this.signingWorkflow = signingWorkflow;
    }

    public String getVerificationToken() {
        return verificationToken;
    }

    public void setVerificationToken(String verificationToken) {
        this.verificationToken = verificationToken;
    }

    public DocumentType getDocumentType() {
        return documentType;
    }

    public void setDocumentType(DocumentType documentType) {
        this.documentType = documentType;
    }

    public String getExternalReference() {
        return externalReference;
    }

    public void setExternalReference(String externalReference) {
        this.externalReference = externalReference;
    }

    public String getSubmissionHash() {
        return submissionHash;
    }

    public void setSubmissionHash(String submissionHash) {
        this.submissionHash = submissionHash;
    }

    public String getSubjectName() {
        return subjectName;
    }

    public String getSubjectIdentifier() {
        return subjectIdentifier;
    }

    public String getSubjectIdentifierLabel() {
        return subjectIdentifierLabel;
    }

    public void setSubject(String name, String identifier, String identifierLabel) {
        this.subjectName = name;
        this.subjectIdentifier = identifier;
        this.subjectIdentifierLabel = identifierLabel;
    }

    public LocalDate getIssueDate() {
        return issueDate;
    }

    public void setIssueDate(LocalDate issueDate) {
        this.issueDate = issueDate;
    }

    public String getCallbackUrl() {
        return callbackUrl;
    }

    public void setCallbackUrl(String callbackUrl) {
        this.callbackUrl = callbackUrl;
    }

    public ApiClient getApiClient() {
        return apiClient;
    }

    public void setApiClient(ApiClient apiClient) {
        this.apiClient = apiClient;
    }

    public String getRequestedByUser() {
        return requestedByUser;
    }

    public String getRequestedByUnit() {
        return requestedByUnit;
    }

    public void setRequestedBy(String user, String unit) {
        this.requestedByUser = user;
        this.requestedByUnit = unit;
    }

    public Instant getSignedAt() {
        return signedAt;
    }

    public void setSignedAt(Instant signedAt) {
        this.signedAt = signedAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public String getRevocationReason() {
        return revocationReason;
    }

    public String getRevokedBy() {
        return revokedBy;
    }

    public void revoke(String reason, String actor, Instant at) {
        this.status = DocumentStatus.REVOKED;
        this.revocationReason = reason;
        this.revokedBy = actor;
        this.revokedAt = at;
        setUpdatedBy(actor);
    }

    public Instant getDeletedAt() {
        return deletedAt;
    }

    public void setDeletedAt(Instant deletedAt) {
        this.deletedAt = deletedAt;
    }
}
