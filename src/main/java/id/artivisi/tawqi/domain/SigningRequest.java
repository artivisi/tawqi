package id.artivisi.tawqi.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "signing_requests")
public class SigningRequest extends BaseAuditableEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "workflow_id", nullable = false)
    private SigningWorkflow workflow;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "signer_id", nullable = false)
    private Signer signer;

    /** Position: the holder in term at submission, the only one who may sign. Institutional: null. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "holder_id", updatable = false)
    private PositionHolder holder;

    @Column(name = "sequence_order", nullable = false)
    private int sequenceOrder;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private SigningRequestStatus status;

    @Column(name = "rejection_reason")
    private String rejectionReason;

    @Enumerated(EnumType.STRING)
    @Column(name = "rejection_kind")
    private RejectionKind rejectionKind;

    @Column(name = "signed_at")
    private Instant signedAt;

    /** Name and title as signed (certificate CN and T), kept when the holder or position is later renamed. */
    @Column(name = "signer_name")
    private String signedName;

    @Column(name = "signer_title")
    private String signedTitle;

    @Embedded
    private SignaturePlacement placement;

    public SigningWorkflow getWorkflow() {
        return workflow;
    }

    public void setWorkflow(SigningWorkflow workflow) {
        this.workflow = workflow;
    }

    public Signer getSigner() {
        return signer;
    }

    public void setSigner(Signer signer) {
        this.signer = signer;
    }

    public PositionHolder getHolder() {
        return holder;
    }

    public void setHolder(PositionHolder holder) {
        this.holder = holder;
    }

    /**
     * Name shown for this signature: as signed once signed; before, the holder's (position) or
     * the key's display name (institutional).
     */
    public String signerName() {
        if (signedName != null) {
            return signedName;
        }
        return holder != null ? holder.getDisplayName() : signer.getDisplayName();
    }

    /** Role line shown for this signature: as signed once signed; before, the signer's current one. */
    public String signerTitle() {
        return signedTitle != null ? signedTitle : signer.roleLabel();
    }

    public int getSequenceOrder() {
        return sequenceOrder;
    }

    public void setSequenceOrder(int sequenceOrder) {
        this.sequenceOrder = sequenceOrder;
    }

    public SigningRequestStatus getStatus() {
        return status;
    }

    public void setStatus(SigningRequestStatus status) {
        this.status = status;
    }

    public String getRejectionReason() {
        return rejectionReason;
    }

    public RejectionKind getRejectionKind() {
        return rejectionKind;
    }

    /** Sets status REJECTED with its kind and reason. */
    public void reject(RejectionKind kind, String reason, String actor) {
        if (kind == null || reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("A rejection needs a kind and a reason");
        }
        this.status = SigningRequestStatus.REJECTED;
        this.rejectionKind = kind;
        this.rejectionReason = reason;
        setUpdatedBy(actor);
    }

    public SignaturePlacement getPlacement() {
        return placement;
    }

    public void setPlacement(SignaturePlacement placement) {
        this.placement = placement;
    }

    public Instant getSignedAt() {
        return signedAt;
    }

    /** Sets status SIGNED with the name and title the signature was made under. */
    public void markSigned(Instant at, String name, String title, String actor) {
        if (at == null || name == null || title == null) {
            throw new IllegalArgumentException("A signature needs its time, name and title");
        }
        this.status = SigningRequestStatus.SIGNED;
        this.signedAt = at;
        this.signedName = name;
        this.signedTitle = title;
        setUpdatedBy(actor);
    }
}
