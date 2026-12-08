package id.artivisi.tawqi.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Personal admin API token: lets a tool act as its owner on {@code /api/v1/admin/**}. Valid
 * while unexpired, unrevoked, and while the owner holds the admin role (checked per request).
 */
@Entity
@Table(name = "admin_api_tokens")
public class AdminApiToken extends BaseAuditableEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "portal_account_id", nullable = false, updatable = false)
    private PortalAccount owner;

    @Column(name = "label", nullable = false, updatable = false)
    private String label;

    @Column(name = "token_prefix", nullable = false, updatable = false)
    private String tokenPrefix;

    @Column(name = "token_hash", nullable = false, unique = true, updatable = false)
    private String tokenHash;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "last_used_at")
    private Instant lastUsedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "revoked_by")
    private String revokedBy;

    protected AdminApiToken() {
    }

    public AdminApiToken(PortalAccount owner, String label, String tokenPrefix, String tokenHash, Instant expiresAt,
                         String actor) {
        this.owner = owner;
        this.label = label;
        this.tokenPrefix = tokenPrefix;
        this.tokenHash = tokenHash;
        this.expiresAt = expiresAt;
        setCreatedBy(actor);
        setUpdatedBy(actor);
    }

    public boolean isUsableAt(Instant now) {
        return revokedAt == null && now.isBefore(expiresAt);
    }

    public void markUsed(Instant at) {
        this.lastUsedAt = at;
    }

    public void revoke(String actor, Instant at) {
        this.revokedAt = at;
        this.revokedBy = actor;
        setUpdatedBy(actor);
    }

    public PortalAccount getOwner() {
        return owner;
    }

    public String getLabel() {
        return label;
    }

    public String getTokenPrefix() {
        return tokenPrefix;
    }

    public String getTokenHash() {
        return tokenHash;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getLastUsedAt() {
        return lastUsedAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public String getRevokedBy() {
        return revokedBy;
    }
}
