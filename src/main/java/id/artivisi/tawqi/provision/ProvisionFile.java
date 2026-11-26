package id.artivisi.tawqi.provision;

import java.util.List;

/**
 * Production data loaded by {@link ProvisionRunner}, bound from the {@code provision} root of
 * {@code tawqi.provision.file}. Every entry is new: an existing code or client name is an error.
 */
public record ProvisionFile(List<DocumentTypeEntry> documentTypes, List<ApiClientEntry> apiClients) {

    public record DocumentTypeEntry(String code, String name) {
    }

    /** {@code signers}: usernames the client may address; may be empty until signers are registered. */
    public record ApiClientEntry(String name, List<String> documentTypes, List<String> signers) {
    }
}
