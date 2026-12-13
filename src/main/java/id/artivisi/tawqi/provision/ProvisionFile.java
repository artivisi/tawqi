package id.artivisi.tawqi.provision;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Production data loaded by {@link ProvisionRunner}, bound from the {@code provision} root of
 * {@code tawqi.provision.file}. Every section must be present; an empty list is allowed.
 * Document types, API clients and positions are new entries: an existing code or client name
 * is an error. Position holders are not provisioned: their SK PDF is uploaded on the admin pages. {@code positionGrants} (add only),
 * {@code portalReturnUrls}, {@code apiClientScopes} and {@code totpResets} change existing records. {@code admins}: emails granted the admin role
 * (the first admin of an installation; later ones are granted on the admin pages).
 */
public record ProvisionFile(
        List<DocumentTypeEntry> documentTypes,
        List<ApiClientEntry> apiClients,
        List<PositionEntry> positions,
        List<PositionGrantEntry> positionGrants,
        List<PortalReturnUrlEntry> portalReturnUrls,
        List<ApiClientScopeEntry> apiClientScopes,
        List<String> totpResets,
        List<String> admins) {

    public record DocumentTypeEntry(String code, String name) {
    }

    /**
     * {@code signers}: usernames the client may address; may be empty until signers are registered.
     * {@code holderAdmin}: the client may also call the holder endpoints of the admin API
     * (appointments, ending holdings, identifier corrections), as an application credential.
     */
    public record ApiClientEntry(String name, List<String> documentTypes, List<String> signers,
                                 Boolean holderAdmin) {
    }

    /**
     * A position: the stable code applications send, its title, the document types it signs,
     * and the clients (existing or created in this file) that may address it. Holders are
     * appointed on the admin pages, where the SK PDF is uploaded.
     */
    public record PositionEntry(String code, String title, List<String> documentTypes, List<String> apiClients) {
    }

    /**
     * Adds to an existing position (created earlier or in this file): document types it may sign
     * and clients that may address it. Only adds; what is already granted counts as unchanged.
     */
    public record PositionGrantEntry(String position, List<String> documentTypes, List<String> apiClients) {
    }

    /** Replaces the document types an existing client may submit. */
    public record ApiClientScopeEntry(String client, List<String> documentTypes) {
    }

    /** Portal "back to application" link for an activation started from {@code client}. */
    public record PortalReturnUrlEntry(String client, String url) {
    }
}
