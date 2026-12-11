package id.artivisi.tawqi.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

/**
 * One person in one position under one appointment SK (docs/signer-types.md). The SK names
 * the person's institutional email; its PDF is stored and hashed. The holder has its own
 * Transit key and certificate, expiring at the end of the term. Holders of one position do
 * not overlap in term while not ended (database exclusion constraint).
 */
@Entity
@Table(name = "position_holders")
public class PositionHolder extends BaseAuditableEntity {

    public static final String ACTING_PREFIX = "Plh. ";

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "signer_id", nullable = false, updatable = false)
    private Signer signer;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "portal_account_id", nullable = false, updatable = false)
    private PortalAccount portalAccount;

    /** Certificate CN: the holder's name with titles, as written in the SK; corrected by {@link #rename}. */
    @Column(name = "display_name", nullable = false)
    private String displayName;

    /** Employee number from the SK; internal to the institution. */
    @Column(name = "nip", nullable = false)
    private String nip;

    /** Lecturers only. */
    @Column(name = "nidn")
    private String nidn;

    @Column(name = "appointment_sk_number", nullable = false, updatable = false)
    private String appointmentSkNumber;

    @Column(name = "appointment_sk_date", nullable = false, updatable = false)
    private LocalDate appointmentSkDate;

    @Column(name = "appointment_sk_sha256", nullable = false, updatable = false)
    private String appointmentSkSha256;

    @Column(name = "appointment_sk_path", nullable = false, updatable = false)
    private String appointmentSkPath;

    @Column(name = "term_start", nullable = false, updatable = false)
    private LocalDate termStart;

    @Column(name = "term_end", nullable = false, updatable = false)
    private LocalDate termEnd;

    /** A Plh (acting holder): stands in for the definitive holder; titled "Plh. <position>". */
    @Column(name = "acting", nullable = false, updatable = false)
    private boolean acting;

    @Column(name = "consent_accepted_at")
    private Instant consentAcceptedAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    @Column(name = "end_reason")
    private String endReason;

    @Column(name = "ended_by")
    private String endedBy;

    protected PositionHolder() {
    }

    /** A holder of {@code position}, which must be a position (personal), not an institutional key. */
    public static PositionHolder appoint(Signer position, PortalAccount account, String displayName, String nip,
                                         String nidn, String appointmentSkNumber, LocalDate appointmentSkDate,
                                         String appointmentSkSha256, String appointmentSkPath, LocalDate termStart,
                                         LocalDate termEnd, boolean acting, String actor) {
        if (position.getType() != SignerType.PERSONAL) {
            throw new IllegalArgumentException(position.getUsername() + " is not a position");
        }
        return new PositionHolder(position, account, displayName, nip, nidn, appointmentSkNumber, appointmentSkDate,
                appointmentSkSha256, appointmentSkPath, termStart, termEnd, acting, actor);
    }

    private PositionHolder(Signer position, PortalAccount account, String displayName, String nip, String nidn,
                           String appointmentSkNumber, LocalDate appointmentSkDate, String appointmentSkSha256,
                           String appointmentSkPath, LocalDate termStart, LocalDate termEnd, boolean acting,
                           String actor) {
        this.signer = position;
        this.acting = acting;
        this.portalAccount = account;
        this.displayName = displayName;
        this.nip = nip;
        this.nidn = nidn;
        this.appointmentSkNumber = appointmentSkNumber;
        this.appointmentSkDate = appointmentSkDate;
        this.appointmentSkSha256 = appointmentSkSha256;
        this.appointmentSkPath = appointmentSkPath;
        this.termStart = termStart;
        this.termEnd = termEnd;
        setCreatedBy(actor);
        setUpdatedBy(actor);
    }

    public String getNip() {
        return nip;
    }

    /** Empty when the holder has no NIDN (not a lecturer). */
    public Optional<String> getNidn() {
        return Optional.ofNullable(nidn);
    }

    /** Within the term of office from the SK on {@code date}, and not ended. */
    public boolean isCurrent(LocalDate date) {
        return !isEnded() && !date.isBefore(termStart) && !date.isAfter(termEnd);
    }

    public boolean isEnded() {
        return endedAt != null;
    }

    public void acceptConsent(Instant at) {
        this.consentAcceptedAt = at;
        setUpdatedBy(portalAccount.getEmail());
    }

    /** New name with titles (degree conferred, error corrected); the caller supersedes the certificate. */
    public void rename(String newDisplayName, String actor) {
        requireNotEnded();
        this.displayName = newDisplayName;
        setUpdatedBy(actor);
    }

    /** Corrected NIP and NIDN; neither is in the certificate. */
    public void correctIdentifiers(String newNip, String newNidn, String actor) {
        requireNotEnded();
        this.nip = newNip;
        this.nidn = newNidn;
        setUpdatedBy(actor);
    }

    private void requireNotEnded() {
        if (isEnded()) {
            throw new IllegalStateException("Holder " + displayName + " of " + signer.getUsername() + " has ended");
        }
    }

    /** Ends the holding; the caller revokes its certificate and rejects its waiting requests. */
    public void end(String reason, String actor, Instant at) {
        if (isEnded()) {
            throw new IllegalStateException("Holder " + displayName + " of " + signer.getUsername()
                    + " has already ended");
        }
        this.endedAt = at;
        this.endReason = reason;
        this.endedBy = actor;
        setUpdatedBy(actor);
    }

    public Signer getSigner() {
        return signer;
    }

    public PortalAccount getPortalAccount() {
        return portalAccount;
    }

    public String getDisplayName() {
        return displayName;
    }

    /** The title this holder signs under: the position title, "Plh. " in front for an acting holder. */
    public String getPosition() {
        return acting ? ACTING_PREFIX + signer.getPosition() : signer.getPosition();
    }

    public boolean isActing() {
        return acting;
    }

    public String getAppointmentSkNumber() {
        return appointmentSkNumber;
    }

    public LocalDate getAppointmentSkDate() {
        return appointmentSkDate;
    }

    public String getAppointmentSkSha256() {
        return appointmentSkSha256;
    }

    public String getAppointmentSkPath() {
        return appointmentSkPath;
    }

    public LocalDate getTermStart() {
        return termStart;
    }

    public LocalDate getTermEnd() {
        return termEnd;
    }

    public Instant getConsentAcceptedAt() {
        return consentAcceptedAt;
    }

    public Instant getEndedAt() {
        return endedAt;
    }

    public String getEndReason() {
        return endReason;
    }

    public String getEndedBy() {
        return endedBy;
    }
}
