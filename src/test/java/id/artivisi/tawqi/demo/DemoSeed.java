package id.artivisi.tawqi.demo;

import id.artivisi.tawqi.domain.SignerType;
import id.artivisi.tawqi.domain.WorkflowType;
import java.time.LocalDate;
import java.util.List;

/** Seed pack, bound from {@code classpath:demo/<pack>/seed.yml} (prefix {@code seed}). */
public record DemoSeed(
        List<DocumentTypeSeed> documentTypes,
        List<SignerSeed> signers,
        List<ApiClientSeed> apiClients,
        List<String> admins,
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
     * One appointment. {@code activated}: the certificate is issued at seeding (the official
     * still enrolls TOTP at the first login); false leaves the holding pending activation.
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
            String endedReason) {
    }

    public record ApiClientSeed(String name, List<String> documentTypes, List<String> signers) {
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
