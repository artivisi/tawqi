package id.artivisi.tawqi.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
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
        @Valid @NotNull Webhook webhook,
        @Valid @NotNull Portal portal,
        @Valid @NotNull Mail mail,
        @Valid @NotNull Branding branding) {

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
     * {@code signBaseUrl} is the portal address used in emails, e.g. {@code https://sign.example.ac.id/}.
     */
    public record Hosts(
            @NotBlank String sign,
            @NotBlank String verify,
            @NotBlank @Pattern(regexp = "https?://.+/") String verifyBaseUrl,
            @NotBlank @Pattern(regexp = "https?://[^/]+/") String signBaseUrl) {

        @AssertTrue(message = "must point to tawqi.hosts.sign")
        public boolean isSignBaseUrlOnSignHost() {
            if (sign == null || signBaseUrl == null) {
                return true; // reported by @NotBlank
            }
            try {
                return sign.equalsIgnoreCase(URI.create(signBaseUrl).getHost());
            } catch (IllegalArgumentException e) {
                return false;
            }
        }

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
            @NotBlank String webhookSecretKey,
            @NotBlank String totpSecretKey) {
    }

    public record Signing(@NotBlank @Pattern(regexp = "[A-Z0-9]+") String documentCodePrefix) {
    }

    /**
     * One attempt plus {@code retryCount} retries, {@code retryDelaySeconds} times the attempt
     * number apart. {@code allowHttpCallbacks}: accept {@code http://} callback URLs, for a
     * sandbox whose client application listens without TLS on the same host; false everywhere
     * else, where a callback must be {@code https://}.
     */
    public record Webhook(
            @NotNull @Positive Integer timeoutSeconds,
            @NotNull @Positive Integer retryCount,
            @NotNull @Positive Integer retryDelaySeconds,
            @NotNull Boolean allowHttpCallbacks) {
    }

    /**
     * Signer portal on the sign host. Login is OIDC through the institution's identity provider
     * (registration {@code sso}, see {@link Sso}); an account is admitted only when the email is
     * verified, its domain (and the {@link Sso#domainClaim}, unless {@code none}) is in
     * {@code allowedEmailDomains} (exact match), and the email belongs to a registered portal
     * account. {@code totpMaxFailures} consecutive wrong codes lock TOTP for
     * {@code totpLockoutMinutes}. {@code totpIssuer} is the title of the entry in the official's
     * authenticator app (the {@code issuer} of the enrollment QR code), e.g. "Tanda Tangan STMIK
     * Tazkia"; it names the function, since the product name means nothing to an official.
     * {@code adminTokenMaxHours} caps the lifetime an admin may choose for an admin API token.
     * {@code signerManagement}: see {@link SignerManagement}.
     */
    public record Portal(
            @NotEmpty List<@NotBlank @Pattern(regexp = "[a-z0-9.-]+") String> allowedEmailDomains,
            @NotBlank String totpIssuer,
            @NotNull @Positive Integer totpMaxFailures,
            @NotNull @Positive Integer totpLockoutMinutes,
            @NotNull @Positive Integer adminTokenMaxHours,
            @NotNull SignerManagement signerManagement,
            @NotNull @Valid Sso sso) {

        public boolean signerManagementExternal() {
            return signerManagement == SignerManagement.EXTERNAL;
        }
    }

    /**
     * Where position holders are managed. {@code LOCAL}: on the admin pages. {@code EXTERNAL}: only
     * the client application pushes them through the admin API; the admin pages refuse appointments,
     * endings and corrections unless the admin states an emergency reason, which is audited as
     * {@code MANUAL_OVERRIDE}.
     */
    public enum SignerManagement { LOCAL, EXTERNAL }

    /**
     * The OIDC identity provider of the portal login ({@code spring.security.oauth2.client}
     * registration and provider {@code sso}). {@code name} is shown to officials ("Masuk dengan
     * Google", "akun Google institusi"). {@code domainClaim}: an ID token claim that must name an
     * allowed domain, or {@code none}. Google: {@code hd}, because anyone can create a personal
     * Google account with an institutional address and Google marks it verified; only {@code hd}
     * shows the account is managed by the institution's Workspace. A provider that issues only
     * institution accounts (Keycloak, Microsoft Entra single tenant) can use {@code none}.
     */
    public record Sso(
            @NotBlank String name,
            @NotBlank @Pattern(regexp = "none|[a-z][a-z0-9_]*") String domainClaim) {

        public boolean checksDomainClaim() {
            return !"none".equals(domainClaim);
        }
    }

    /**
     * Outgoing email through {@code spring.mail.*}. Pending messages are polled every
     * {@code pollSeconds}; a failed send is retried {@code retryCount} times,
     * {@code retryDelaySeconds} times the attempt number apart. {@code securityNoticeRecipients}
     * (e.g. IT and SDM) receive a copy of every authenticator enrollment and position
     * activation, so a takeover of an official's mailbox cannot hide one.
     */
    public record Mail(
            @NotBlank String from,
            @NotEmpty List<@NotBlank @Email String> securityNoticeRecipients,
            @NotNull @Positive Integer pollSeconds,
            @NotNull @Positive Integer retryCount,
            @NotNull @Positive Integer retryDelaySeconds) {
    }

    /**
     * The institution's look on every page: {@code primaryColor} for header bands, buttons and
     * links (white text on it), {@code accentColor} for the current place in navigation, and
     * {@code logo}, an SVG or PNG file shown in the header. Shades are derived in the
     * stylesheet; the checks below hold for the derived header shade too.
     */
    public record Branding(
            @NotBlank @Pattern(regexp = "#[0-9a-fA-F]{6}") String primaryColor,
            @NotBlank @Pattern(regexp = "#[0-9a-fA-F]{6}") String accentColor,
            @NotBlank String logo) {

        /** Text contrast WCAG AA for normal text. */
        public static final double MIN_CONTRAST = 4.5;

        @AssertTrue(message = "must be a readable .svg or .png file")
        public boolean isLogoReadable() {
            if (logo == null || logo.isBlank()) {
                return true; // reported by @NotBlank
            }
            String name = logo.toLowerCase(Locale.ROOT);
            return (name.endsWith(".svg") || name.endsWith(".png")) && Files.isReadable(Path.of(logo));
        }

        @AssertTrue(message = "must give white text a contrast of at least 4.5:1")
        public boolean isPrimaryColorReadable() {
            if (!Colors.isHex(primaryColor)) {
                return true; // reported by @Pattern
            }
            return Colors.contrast("#ffffff", primaryColor) >= MIN_CONTRAST;
        }

        @AssertTrue(message = "must give a contrast of at least 4.5:1 on the header (accent lightened, primary darkened)")
        public boolean isAccentColorReadable() {
            if (!Colors.isHex(primaryColor) || !Colors.isHex(accentColor)) {
                return true; // reported by @Pattern
            }
            return Colors.contrast(Colors.headerAccent(accentColor), Colors.headerBand(primaryColor)) >= MIN_CONTRAST;
        }
    }
}
