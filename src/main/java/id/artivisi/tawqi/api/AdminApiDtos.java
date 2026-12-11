package id.artivisi.tawqi.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Request and response bodies of the admin API ({@code /api/v1/admin/}). */
public final class AdminApiDtos {

    private AdminApiDtos() {
    }

    /** {@code PENDING_ACTIVATION}: appointed, no active certificate yet; {@code ENDED}: holding or term over. */
    public enum HolderStatus { PENDING_ACTIVATION, ACTIVE, ENDED }

    public record HolderInfo(UUID id, String position, String email, String displayName, String nip, String nidn,
                             String skNumber, LocalDate skDate, String skSha256, LocalDate termStart,
                             LocalDate termEnd, boolean acting, HolderStatus status) {
    }

    public record PositionInfo(String code, String title, List<String> documentTypes, List<String> applications,
                               boolean ended, List<HolderInfo> holders) {
    }

    public record NewPositionRequest(@NotBlank String code, @NotBlank String title,
                                     @NotEmpty List<String> documentTypes, @NotNull List<String> applications) {
    }

    /**
     * Fields of the SK; {@code emailNamedInSk} only when the email is printed in the SK.
     * {@code acting}: a Plh (Pelaksana Harian) who stands in for the definitive holder; titled
     * "Plh. <position title>".
     */
    public record AppointmentRequest(@NotBlank String position, @NotBlank String email, @NotBlank String displayName,
                                     @NotBlank String nip, String nidn, @NotBlank String skNumber,
                                     @NotNull LocalDate skDate, @NotNull LocalDate termStart,
                                     @NotNull LocalDate termEnd, @NotNull Boolean emailNamedInSk,
                                     @NotNull Boolean acting) {
    }

    /**
     * Result of a check: {@code APPOINT} when {@code POST appointments} would appoint (and email
     * the activation invitation), {@code ALREADY_APPOINTED} when this SK already appointed
     * {@code holder} to the position. A refused check is a 400 or 409 problem instead.
     */
    public enum CheckOutcome { APPOINT, ALREADY_APPOINTED }

    public record AppointmentCheckResponse(CheckOutcome outcome, String position, String positionTitle, String email,
                                           boolean accountExists, HolderInfo holder) {
    }

    public record IdentifiersRequest(@NotBlank String nip, String nidn, @NotBlank String reason) {
    }

    public record EndRequest(@NotBlank String reason) {
    }

    /**
     * A change made on the admin pages while holders are managed by the client application.
     * {@code change}: appoint, end, rename or identifiers; {@code entityType}: PositionHolder, or
     * Signer (the position) for an appointment.
     */
    public record ManualOverride(java.time.Instant at, String actor, String change, String entityType,
                                 UUID entityId, String reason) {
    }
}
