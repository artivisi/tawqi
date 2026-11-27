package id.artivisi.tawqi.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One person in the signer portal: Google login (OIDC subject), TOTP, and the in-person
 * identity check. Holds one personal {@link Signer} per position.
 */
@Entity
@Table(name = "portal_accounts")
public class PortalAccount extends BaseAuditableEntity {

    @Column(name = "email", nullable = false, updatable = false)
    private String email;

    @Column(name = "oidc_subject")
    private String oidcSubject;

    @Column(name = "identity_checked_at")
    private Instant identityCheckedAt;

    @Column(name = "identity_checked_by")
    private String identityCheckedBy;

    @Column(name = "identity_documents")
    private String identityDocuments;

    @Column(name = "totp_secret_ciphertext")
    private String totpSecretCiphertext;

    @Column(name = "totp_enrolled_at")
    private Instant totpEnrolledAt;

    @Column(name = "totp_last_step")
    private Long totpLastStep;

    @Column(name = "totp_failed_attempts", nullable = false)
    private int totpFailedAttempts;

    @Column(name = "totp_locked_until")
    private Instant totpLockedUntil;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    @Column(name = "admin_granted_at")
    private Instant adminGrantedAt;

    @Column(name = "admin_granted_by")
    private String adminGrantedBy;

    @OneToMany(mappedBy = "portalAccount")
    private List<Signer> signers = new ArrayList<>();

    protected PortalAccount() {
    }

    private PortalAccount(String normalizedEmail, String actor, int totpFailedAttempts) {
        this.email = normalizedEmail;
        this.totpFailedAttempts = totpFailedAttempts;
        setCreatedBy(actor);
        setUpdatedBy(actor);
    }

    public static PortalAccount create(String email, String actor) {
        return new PortalAccount(normalizeEmail(email), actor, 0);
    }

    public static String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("email is required");
        }
        return email.trim().toLowerCase(Locale.ROOT);
    }

    public void recordIdentityCheck(Instant at, String checkedBy, String documents, String actor) {
        this.identityCheckedAt = at;
        this.identityCheckedBy = checkedBy;
        this.identityDocuments = documents;
        setUpdatedBy(actor);
    }

    public boolean isIdentityChecked() {
        return identityCheckedAt != null;
    }

    public void bindOidcSubject(String subject) {
        if (oidcSubject != null) {
            throw new IllegalStateException("Account " + email + " is already bound to an OIDC subject");
        }
        this.oidcSubject = subject;
        setUpdatedBy(email);
    }

    public void recordLogin(Instant at) {
        this.lastLoginAt = at;
        setUpdatedBy(email);
    }

    public boolean isAdmin() {
        return adminGrantedAt != null;
    }

    public void grantAdmin(Instant at, String actor) {
        if (isAdmin()) {
            throw new IllegalStateException("Account " + email + " is already an admin");
        }
        this.adminGrantedAt = at;
        this.adminGrantedBy = actor;
        setUpdatedBy(actor);
    }

    public void revokeAdmin(String actor) {
        if (!isAdmin()) {
            throw new IllegalStateException("Account " + email + " is not an admin");
        }
        this.adminGrantedAt = null;
        this.adminGrantedBy = null;
        setUpdatedBy(actor);
    }

    public Instant getAdminGrantedAt() {
        return adminGrantedAt;
    }

    public String getAdminGrantedBy() {
        return adminGrantedBy;
    }

    public Instant getTotpEnrolledAt() {
        return totpEnrolledAt;
    }

    public int getTotpFailedAttempts() {
        return totpFailedAttempts;
    }

    public boolean isTotpEnrolled() {
        return totpEnrolledAt != null;
    }

    public void enrollTotp(String secretCiphertext, long acceptedStep, Instant at) {
        this.totpSecretCiphertext = secretCiphertext;
        this.totpEnrolledAt = at;
        this.totpLastStep = acceptedStep;
        this.totpFailedAttempts = 0;
        this.totpLockedUntil = null;
        setUpdatedBy(email);
    }

    /** Clears TOTP so the person enrolls a new device at the next activation. */
    public void resetTotp(String actor) {
        this.totpSecretCiphertext = null;
        this.totpEnrolledAt = null;
        this.totpLastStep = null;
        this.totpFailedAttempts = 0;
        this.totpLockedUntil = null;
        setUpdatedBy(actor);
    }

    public boolean isTotpLocked(Instant now) {
        return totpLockedUntil != null && now.isBefore(totpLockedUntil);
    }

    public void recordTotpSuccess(long step) {
        this.totpLastStep = step;
        this.totpFailedAttempts = 0;
        this.totpLockedUntil = null;
        setUpdatedBy(email);
    }

    /** Returns true when this failure locks the account. */
    public boolean recordTotpFailure(int maxFailures, Instant lockUntil) {
        this.totpFailedAttempts++;
        setUpdatedBy(email);
        if (totpFailedAttempts >= maxFailures) {
            this.totpLockedUntil = lockUntil;
            this.totpFailedAttempts = 0;
            return true;
        }
        return false;
    }

    public String getEmail() {
        return email;
    }

    public String getOidcSubject() {
        return oidcSubject;
    }

    public Instant getIdentityCheckedAt() {
        return identityCheckedAt;
    }

    public String getIdentityCheckedBy() {
        return identityCheckedBy;
    }

    public String getIdentityDocuments() {
        return identityDocuments;
    }

    public String getTotpSecretCiphertext() {
        return totpSecretCiphertext;
    }

    public Long getTotpLastStep() {
        return totpLastStep;
    }

    public Instant getTotpLockedUntil() {
        return totpLockedUntil;
    }

    public Instant getLastLoginAt() {
        return lastLoginAt;
    }

    public List<Signer> getSigners() {
        return signers;
    }
}
