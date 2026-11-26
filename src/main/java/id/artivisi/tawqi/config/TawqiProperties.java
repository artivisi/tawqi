package id.artivisi.tawqi.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.net.URI;
import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Installation configuration. Every property is required; there are no defaults
 * (docs/deployment.md, "Configuration"). A missing or invalid value fails startup
 * with the property name in the binding error.
 */
@Validated
@ConfigurationProperties(prefix = "tawqi")
public record TawqiProperties(
        @Valid @NotNull Institution institution,
        @Valid @NotNull Hosts hosts,
        @Valid @NotNull Storage storage,
        @Valid @NotNull OpenBao openbao,
        @Valid @NotNull Signing signing,
        @Valid @NotNull Webhook webhook) {

    /**
     * Legal body this installation signs for. {@code name} becomes O= in every certificate.
     * {@code timeZone} is used only to display times on pages (storage is UTC).
     */
    public record Institution(
            @NotBlank String name,
            @NotBlank @Pattern(regexp = "[a-z0-9-]+") String code,
            @NotNull ZoneId timeZone) {
    }

    /**
     * Host-based routing (docs/deployment.md, "Hostnames"). Hostnames without port.
     * {@code verifyBaseUrl} is the prefix printed in QR codes; the verification token is appended.
     */
    public record Hosts(
            @NotBlank String sign,
            @NotBlank String verify,
            @NotBlank @Pattern(regexp = "https?://.+/") String verifyBaseUrl) {

        @AssertTrue(message = "must point to tawqi.hosts.verify")
        public boolean isVerifyBaseUrlOnVerifyHost() {
            if (verify == null || verifyBaseUrl == null) {
                return true; // reported by @NotBlank
            }
            try {
                return verify.equalsIgnoreCase(URI.create(verifyBaseUrl).getHost());
            } catch (IllegalArgumentException e) {
                return false;
            }
        }

        @AssertTrue(message = "sign and verify hostnames must differ")
        public boolean isSignAndVerifyDistinct() {
            return sign == null || verify == null || !sign.equalsIgnoreCase(verify);
        }
    }

    public record Storage(@NotBlank String path) {
    }

    /** OpenBao mounts of this installation. Created by docker/openbao/institution.sh. */
    public record OpenBao(
            @NotBlank String pkiMount,
            @NotBlank String transitMount,
            @NotBlank String transitKeyPrefix,
            @NotBlank String webhookSecretKey) {
    }

    public record Signing(@NotBlank @Pattern(regexp = "[A-Z0-9]+") String documentCodePrefix) {
    }

    /** One attempt plus {@code retryCount} retries, {@code retryDelaySeconds} times the attempt number apart. */
    public record Webhook(
            @NotNull @Positive Integer timeoutSeconds,
            @NotNull @Positive Integer retryCount,
            @NotNull @Positive Integer retryDelaySeconds) {
    }
}
