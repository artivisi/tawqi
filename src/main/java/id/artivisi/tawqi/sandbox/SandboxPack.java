package id.artivisi.tawqi.sandbox;

import id.artivisi.tawqi.domain.SignerType;
import id.artivisi.tawqi.domain.WorkflowType;
import java.time.LocalDate;
import java.util.List;

/** Sandbox pack, bound from the {@code seed} root of {@code tawqi.sandbox.pack}. */
public record SandboxPack(
        List<DocumentTypeSeed> documentTypes,
        List<SignerSeed> signers,
        List<ApiClientSeed> apiClients,
        List<String> admins,
        List<AdminTokenSeed> adminTokens,
        List<DocumentSeed> documents) {

    public record DocumentTypeSeed(String code, String name) {
    }

    /**
     * Per-type fields follow docs/signer-types.md; the others stay null. A personal signer
     * (position) lists its holders in appointment order; an empty list is a position without
     * a holder.
     */
    public record SignerSeed(
            String username,
            SignerType type,
            String position,
            List<HolderSeed> holders,
            String displayName,
            String unitName,
            String authorisingSkNumber,
            LocalDate authorisingSkDate,
            String accountablePosition,
            List<String> documentTypes) {
    }

    /**
     * One appointment. {@code activated} with {@code totpSecret} (base32): enrolled and activated
     * at seeding, so a test computes the official's codes; {@code activated} without it: the
     * certificate is issued and the official enrolls TOTP at the first login; false leaves the
     * holding pending activation.
     * {@code endedReason}: the holding is ended early with this reason after it is seeded.
     */
    public record HolderSeed(
            String displayName,
            String nip,
            String nidn,
            String email,
            String appointmentSkNumber,
            LocalDate appointmentSkDate,
            LocalDate termStart,
            LocalDate termEnd,
            Boolean activated,
            String totpSecret,
            String endedReason) {
    }

    /**
     * {@code apiKey}: {@code tq_} and 43 base64url characters; {@code webhookSecret}: 43 base64url
     * characters. Fixed, so the client application's tests know them.
     */
    public record ApiClientSeed(String name, List<String> documentTypes, List<String> signers, String apiKey,
                                String webhookSecret) {
    }

    /**
     * An admin API token with a fixed value ({@code tqa_} and 43 base64url characters) for an
     * admin listed in {@code admins}; valid for {@code tawqi.portal.admin-token-max-hours}.
     */
    public record AdminTokenSeed(String email, String label, String token) {
    }

    public enum Outcome { PENDING, PARTIALLY_SIGNED, SIGNED, REJECTED, REVOKED }

    public record Subject(String name, String identifier, String identifierLabel) {
    }

    public record RequestedBy(String user, String unit) {
    }

    /**
     * A letter rendered to PDF and taken through the API-equivalent service calls.
     * With {@code institutionalKey} set it is signed unattended (sign-now); otherwise it is
     * submitted for {@code signers} and driven to {@code outcome}. {@code callbackUrl}, when set,
     * receives the webhooks (an unreachable URL shows failed deliveries on the admin pages).
     */
    public record DocumentSeed(
            String externalReference,
            String client,
            String documentType,
            String title,
            String letterNumber,
            Subject subject,
            LocalDate issueDate,
            List<String> body,
            WorkflowType workflow,
            List<String> signers,
            String institutionalKey,
            RequestedBy requestedBy,
            Outcome outcome,
            String reason,
            String callbackUrl) {
    }
}
