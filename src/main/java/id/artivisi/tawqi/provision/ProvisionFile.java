package id.artivisi.tawqi.provision;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Production data loaded by {@link ProvisionRunner}, bound from the {@code provision} root of
 * {@code tawqi.provision.file}. Every section must be present; an empty list is allowed.
 * Document types, API clients and signers are new entries: an existing code, client name or
 * signer username is an error. {@code portalReturnUrls}, {@code apiClientScopes} and
 * {@code totpResets} change existing records. {@code admins}: emails granted the admin role
 * (the first admin of an installation; later ones are granted on the admin pages).
 */
public record ProvisionFile(
        List<DocumentTypeEntry> documentTypes,
        List<ApiClientEntry> apiClients,
        List<PersonalSignerEntry> personalSigners,
        List<PortalReturnUrlEntry> portalReturnUrls,
        List<ApiClientScopeEntry> apiClientScopes,
        List<String> totpResets,
        List<String> admins) {

    public record DocumentTypeEntry(String code, String name) {
    }

    /** {@code signers}: usernames the client may address; may be empty until signers are registered. */
    public record ApiClientEntry(String name, List<String> documentTypes, List<String> signers) {
    }

    /**
     * One position of one official, from the appointment SK. {@code apiClients}: existing or
     * new clients that may address this signer. {@code identityCheck}: the in-person check;
     * may be null when it has not happened yet (activation then waits for it).
     */
    public record PersonalSignerEntry(
            String username, String displayName, String email, String position,
            String appointmentSkNumber, LocalDate appointmentSkDate, LocalDate termStart, LocalDate termEnd,
            List<String> documentTypes, List<String> apiClients, IdentityCheckEntry identityCheck) {
    }

    public record IdentityCheckEntry(Instant checkedAt, String checkedBy, String documents) {
    }

    /** Replaces the document types an existing client may submit. */
    public record ApiClientScopeEntry(String client, List<String> documentTypes) {
    }

    /** Portal "back to application" link for an activation started from {@code client}. */
    public record PortalReturnUrlEntry(String client, String url) {
    }
}
