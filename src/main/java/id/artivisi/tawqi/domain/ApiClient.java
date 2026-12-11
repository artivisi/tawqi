package id.artivisi.tawqi.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** A client application with one API key, scoped to document types and signers. */
@Entity
@Table(name = "api_clients")
public class ApiClient extends BaseAuditableEntity {

    @Column(name = "name", nullable = false, unique = true, updatable = false)
    private String name;

    @Column(name = "key_prefix", nullable = false)
    private String keyPrefix;

    @Column(name = "key_hash", nullable = false, unique = true)
    private String keyHash;

    @Column(name = "webhook_secret_ciphertext", nullable = false)
    private String webhookSecretCiphertext;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    /** Portal "back to application" link after an activation started from this client; null for none. */
    @Column(name = "portal_return_url")
    private String portalReturnUrl;

    @Column(name = "revoked_by")
    private String revokedBy;

    /** May call the holder endpoints of the admin API (appointments, end, identifiers). */
    @Column(name = "holder_admin", nullable = false)
    private boolean holderAdmin;

    @ManyToMany
    @JoinTable(name = "api_client_document_types",
            joinColumns = @JoinColumn(name = "api_client_id"),
            inverseJoinColumns = @JoinColumn(name = "document_type_code"))
    private Set<DocumentType> documentTypes = new HashSet<>();

    @ManyToMany
    @JoinTable(name = "api_client_signers",
            joinColumns = @JoinColumn(name = "api_client_id"),
            inverseJoinColumns = @JoinColumn(name = "signer_id"))
    private Set<Signer> signers = new HashSet<>();

    protected ApiClient() {
    }

    public ApiClient(String name, String keyPrefix, String keyHash, String webhookSecretCiphertext, String actor) {
        this.name = name;
        this.keyPrefix = keyPrefix;
        this.keyHash = keyHash;
        this.webhookSecretCiphertext = webhookSecretCiphertext;
        setCreatedBy(actor);
        setUpdatedBy(actor);
    }

    public boolean mayUseDocumentType(String code) {
        return documentTypes.stream().anyMatch(t -> t.getCode().equals(code));
    }

    public boolean mayUseSigner(UUID signerId) {
        return signers.stream().anyMatch(s -> s.getId().equals(signerId));
    }

    public boolean isHolderAdmin() {
        return holderAdmin;
    }

    public void grantHolderAdmin(String actor) {
        this.holderAdmin = true;
        setUpdatedBy(actor);
    }

    public boolean isRevoked() {
        return revokedAt != null;
    }

    public void revoke(String actor, Instant at) {
        this.revokedAt = at;
        this.revokedBy = actor;
        setUpdatedBy(actor);
    }

    /** New API key and webhook secret; the old key stops working at commit. */
    public void replaceCredentials(String keyPrefix, String keyHash, String webhookSecretCiphertext, String actor) {
        if (isRevoked()) {
            throw new IllegalStateException("API client " + name + " is revoked");
        }
        this.keyPrefix = keyPrefix;
        this.keyHash = keyHash;
        this.webhookSecretCiphertext = webhookSecretCiphertext;
        setUpdatedBy(actor);
    }

    public String getRevokedBy() {
        return revokedBy;
    }

    public String getPortalReturnUrl() {
        return portalReturnUrl;
    }

    public void setPortalReturnUrl(String portalReturnUrl, String actor) {
        this.portalReturnUrl = portalReturnUrl;
        setUpdatedBy(actor);
    }

    public String getName() {
        return name;
    }

    public String getKeyPrefix() {
        return keyPrefix;
    }

    public String getKeyHash() {
        return keyHash;
    }

    public String getWebhookSecretCiphertext() {
        return webhookSecretCiphertext;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public Set<DocumentType> getDocumentTypes() {
        return documentTypes;
    }

    public Set<Signer> getSigners() {
        return signers;
    }
}
