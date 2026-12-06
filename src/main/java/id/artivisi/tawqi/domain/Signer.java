package id.artivisi.tawqi.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * What applications address (docs/signer-types.md): a position (personal), whose holders
 * change over time, or an institutional key. Per-type columns are enforced by check
 * constraints; use the factory methods.
 */
@Entity
@Table(name = "signers")
public class Signer extends BaseAuditableEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, updatable = false)
    private SignerType type;

    /** Stable code applications send: position code (personal) or institutionalKey (institutional). */
    @Column(name = "username", nullable = false, unique = true, updatable = false)
    private String username;

    /** Personal: position title (certificate T, printed under the holder's name); changed by {@link #retitle}. */
    @Column(name = "position")
    private String position;

    /** Institutional: certificate CN (unit or service name). Personal: null; the holder's name is used. */
    @Column(name = "display_name")
    private String displayName;

    // Institutional
    @Column(name = "unit_name")
    private String unitName;

    @Column(name = "authorising_sk_number")
    private String authorisingSkNumber;

    @Column(name = "authorising_sk_date")
    private LocalDate authorisingSkDate;

    @Column(name = "accountable_position")
    private String accountablePosition;

    @ManyToMany
    @JoinTable(name = "signer_document_types",
            joinColumns = @JoinColumn(name = "signer_id"),
            inverseJoinColumns = @JoinColumn(name = "document_type_code"))
    private Set<DocumentType> allowedDocumentTypes = new HashSet<>();

    /** When the position was abolished or the key withdrawn; null while it is addressable. */
    @Column(name = "deleted_at")
    private Instant deletedAt;

    @Column(name = "end_reason")
    private String endReason;

    @Column(name = "ended_by")
    private String endedBy;

    @OneToMany(mappedBy = "signer")
    private List<SignerCertificate> certificates = new ArrayList<>();

    @OneToMany(mappedBy = "signer")
    private List<PositionHolder> holders = new ArrayList<>();

    protected Signer() {
    }

    /** A position; its holders are {@link PositionHolder}s. */
    public static Signer personal(String code, String position, String actor) {
        Signer s = new Signer();
        s.type = SignerType.PERSONAL;
        s.username = code;
        s.position = position;
        s.setCreatedBy(actor);
        s.setUpdatedBy(actor);
        return s;
    }

    public static Signer institutional(String username, String displayName, String unitName,
                                       String authorisingSkNumber, LocalDate authorisingSkDate,
                                       String accountablePosition, String actor) {
        Signer s = new Signer();
        s.type = SignerType.INSTITUTIONAL;
        s.username = username;
        s.displayName = displayName;
        s.unitName = unitName;
        s.authorisingSkNumber = authorisingSkNumber;
        s.authorisingSkDate = authorisingSkDate;
        s.accountablePosition = accountablePosition;
        s.setCreatedBy(actor);
        s.setUpdatedBy(actor);
        return s;
    }

    public boolean isAllowedToSign(String documentTypeCode) {
        return allowedDocumentTypes.stream().anyMatch(t -> t.getCode().equals(documentTypeCode));
    }

    /** New title of a position with the same duties; the caller supersedes its holders' certificates. */
    public void retitle(String newTitle, String actor) {
        if (type != SignerType.PERSONAL) {
            throw new IllegalStateException(username + " is not a position");
        }
        if (isEnded()) {
            throw new IllegalStateException("Position " + username + " has ended");
        }
        this.position = newTitle;
        setUpdatedBy(actor);
    }

    /** Role line shown with the name: position (personal) or unit with SK reference (institutional). */
    public String roleLabel() {
        return switch (type) {
            case PERSONAL -> position;
            case INSTITUTIONAL -> unitName + ", SK " + authorisingSkNumber;
        };
    }

    public SignerType getType() {
        return type;
    }

    public String getUsername() {
        return username;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getPosition() {
        return position;
    }

    public String getUnitName() {
        return unitName;
    }

    public String getAuthorisingSkNumber() {
        return authorisingSkNumber;
    }

    public LocalDate getAuthorisingSkDate() {
        return authorisingSkDate;
    }

    public String getAccountablePosition() {
        return accountablePosition;
    }

    public Set<DocumentType> getAllowedDocumentTypes() {
        return allowedDocumentTypes;
    }

    public Instant getDeletedAt() {
        return deletedAt;
    }

    public boolean isEnded() {
        return deletedAt != null;
    }

    /** Ends the signer; the caller revokes its certificate. */
    public void end(String reason, String actor, Instant at) {
        if (isEnded()) {
            throw new IllegalStateException("Signer " + username + " has already ended");
        }
        this.deletedAt = at;
        this.endReason = reason;
        this.endedBy = actor;
        setUpdatedBy(actor);
    }

    public String getEndReason() {
        return endReason;
    }

    public String getEndedBy() {
        return endedBy;
    }

    public List<SignerCertificate> getCertificates() {
        return certificates;
    }

    /** All holders of this position, ended ones included. */
    public List<PositionHolder> getHolders() {
        return holders;
    }
}
