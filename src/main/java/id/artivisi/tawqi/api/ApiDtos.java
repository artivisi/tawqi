package id.artivisi.tawqi.api;

import id.artivisi.tawqi.domain.DocumentStatus;
import id.artivisi.tawqi.domain.SignaturePlacement;
import id.artivisi.tawqi.domain.SigningRequestStatus;
import id.artivisi.tawqi.domain.WorkflowType;
import id.artivisi.tawqi.service.Commands;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Request and response bodies of /api/v1 (docs/developer-guide/README.md). No field has a default. */
public final class ApiDtos {

    private ApiDtos() {
    }

    public record Subject(
            @NotBlank @Size(max = 255) String name,
            @Size(max = 255) String identifier,
            @Size(max = 100) String identifierLabel) {

        Commands.Subject toCommand() {
            return new Commands.Subject(name, identifier, identifierLabel);
        }
    }

    public record Placement(
            @NotNull Integer page,
            @NotNull Float x,
            @NotNull Float y,
            @NotNull Float width,
            @NotNull Float height) {

        SignaturePlacement toDomain() {
            return new SignaturePlacement(page, x, y, width, height);
        }
    }

    public record SignerEntry(
            @NotBlank String username,
            @Valid @NotNull Placement signaturePlacement) {
    }

    public record RequestedBy(
            @NotBlank @Size(max = 255) String user,
            @Size(max = 255) String unit) {
    }

    /** Metadata part of POST /documents. */
    public record SubmitRequest(
            @NotBlank @Size(max = 255) String externalReference,
            @NotBlank String documentType,
            @NotBlank @Size(max = 500) String title,
            @Valid @NotNull Subject subject,
            @NotNull LocalDate issueDate,
            @NotEmpty List<@Valid @NotNull SignerEntry> signers,
            @NotNull WorkflowType workflow,
            @NotBlank @Size(max = 1000) @Pattern(regexp = "https://\\S+", message = "must be an https URL")
            String callbackUrl) {
    }

    /** Metadata part of POST /documents/sign-now. */
    public record SignNowRequest(
            @NotBlank @Size(max = 255) String externalReference,
            @NotBlank String documentType,
            @NotBlank @Size(max = 500) String title,
            @Valid @NotNull Subject subject,
            @NotNull LocalDate issueDate,
            @NotBlank String institutionalKey,
            @Valid @NotNull RequestedBy requestedBy,
            @Valid @NotNull Placement signaturePlacement) {
    }

    public record RevokeRequest(@NotBlank String reason) {
    }

    public record SignerStatus(
            String username,
            String name,
            String role,
            int order,
            SigningRequestStatus status,
            Instant signedAt,
            String rejectionReason) {
    }

    public record DocumentResponse(
            UUID id,
            String documentCode,
            String externalReference,
            String documentType,
            String title,
            DocumentStatus status,
            String verificationToken,
            String verificationUrl,
            List<SignerStatus> signers,
            Instant createdAt,
            Instant signedAt,
            Instant revokedAt,
            String revocationReason) {
    }
}
