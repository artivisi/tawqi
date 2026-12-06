package id.artivisi.tawqi.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "signer_certificates")
public class SignerCertificate extends BaseAuditableEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "signer_id", nullable = false)
    private Signer signer;

    /** Personal: the holder this certificate was issued to. Institutional: null. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "holder_id", updatable = false)
    private PositionHolder holder;

    @Column(name = "transit_key_name", nullable = false)
    private String transitKeyName;

    @Column(name = "certificate_serial", nullable = false)
    private String certificateSerial;

    @Column(name = "certificate_pem", columnDefinition = "TEXT", nullable = false)
    private String certificatePem;

    @Column(name = "issuing_ca_pem", columnDefinition = "TEXT", nullable = false)
    private String issuingCaPem;

    @Column(name = "issued_at", nullable = false)
    private Instant issuedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "revocation_reason")
    private String revocationReason;

    /** Marks the certificate revoked; the caller revokes it in OpenBao (CRL). */
    public void revoke(String reason, Instant at, String actor) {
        if (revokedAt != null) {
            throw new IllegalStateException("Certificate " + certificateSerial + " is already revoked");
        }
        this.revokedAt = at;
        this.revocationReason = reason;
        this.active = false;
        setUpdatedBy(actor);
    }

    public String getRevocationReason() {
        return revocationReason;
    }

    public PositionHolder getHolder() {
        return holder;
    }

    public void setHolder(PositionHolder holder) {
        this.holder = holder;
    }

    public Signer getSigner() {
        return signer;
    }

    public void setSigner(Signer signer) {
        this.signer = signer;
    }

    public String getTransitKeyName() {
        return transitKeyName;
    }

    public void setTransitKeyName(String transitKeyName) {
        this.transitKeyName = transitKeyName;
    }

    public String getCertificateSerial() {
        return certificateSerial;
    }

    public void setCertificateSerial(String certificateSerial) {
        this.certificateSerial = certificateSerial;
    }

    public String getCertificatePem() {
        return certificatePem;
    }

    public void setCertificatePem(String certificatePem) {
        this.certificatePem = certificatePem;
    }

    public String getIssuingCaPem() {
        return issuingCaPem;
    }

    public void setIssuingCaPem(String issuingCaPem) {
        this.issuingCaPem = issuingCaPem;
    }

    public Instant getIssuedAt() {
        return issuedAt;
    }

    public void setIssuedAt(Instant issuedAt) {
        this.issuedAt = issuedAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public void setRevokedAt(Instant revokedAt) {
        this.revokedAt = revokedAt;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }
}
