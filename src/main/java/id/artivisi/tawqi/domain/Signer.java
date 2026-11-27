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
 * A personal or institutional signer (docs/signer-types.md). Per-type columns are
 * enforced by check constraints; use the factory methods.
 */
@Entity
@Table(name = "signers")
public class Signer extends BaseAuditableEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, updatable = false)
    private SignerType type;

    /** Portal login (personal) or institutionalKey value in sign-now (institutional). */
    @Column(name = "username", nullable = false, unique = true, updatable = false)
    private String username;

    /** Certificate CN: official's name with titles, or unit/service name. */
    @Column(name = "display_name", nullable = false)
    private String displayName;

    /** Personal: the person holding this position. Institutional: null. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "portal_account_id")
    private PortalAccount portalAccount;

    /** Personal: when the consent statement was accepted at this position's activation. */
    @Column(name = "consent_accepted_at")
    private Instant consentAcceptedAt;

    // Personal
    @Column(name = "position")
    private String position;

    @Column(name = "appointment_sk_number")
    private String appointmentSkNumber;

    @Column(name = "appointment_sk_date")
    private LocalDate appointmentSkDate;

    @Column(name = "term_start")
    private LocalDate termStart;

    @Column(name = "term_end")
    private LocalDate termEnd;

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

    /** When the signer was ended (term over, moved, misuse); null while it may sign. */
    @Column(name = "deleted_at")
    private Instant deletedAt;

    @Column(name = "end_reason")
    private String endReason;

    @Column(name = "ended_by")
    private String endedBy;

    @OneToMany(mappedBy = "signer")
    private List<SignerCertificate> certificates = new ArrayList<>();

    protected Signer() {
    }

    public static Signer personal(String username, String displayName, PortalAccount account, String position,
                                  String appointmentSkNumber, LocalDate appointmentSkDate,
                                  LocalDate termStart, LocalDate termEnd, String actor) {
        Signer s = new Signer();
        s.type = SignerType.PERSONAL;
        s.username = username;
        s.displayName = displayName;
        s.portalAccount = account;
        s.position = position;
        s.appointmentSkNumber = appointmentSkNumber;
        s.appointmentSkDate = appointmentSkDate;
        s.termStart = termStart;
        s.termEnd = termEnd;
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

    public PortalAccount getPortalAccount() {
        return portalAccount;
    }

    public Instant getConsentAcceptedAt() {
        return consentAcceptedAt;
    }

    public void acceptConsent(Instant at) {
        if (type != SignerType.PERSONAL) {
            throw new IllegalStateException("Consent applies to personal signers only: " + username);
        }
        this.consentAcceptedAt = at;
        setUpdatedBy(portalAccount.getEmail());
    }

    /** Within the term of office from the appointment SK, on {@code date} (personal only). */
    public boolean isInTerm(LocalDate date) {
        return !date.isBefore(termStart) && !date.isAfter(termEnd);
    }

    public String getPosition() {
        return position;
    }

    public String getAppointmentSkNumber() {
        return appointmentSkNumber;
    }

    public LocalDate getAppointmentSkDate() {
        return appointmentSkDate;
    }

    public LocalDate getTermStart() {
        return termStart;
    }

    public LocalDate getTermEnd() {
        return termEnd;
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
}
