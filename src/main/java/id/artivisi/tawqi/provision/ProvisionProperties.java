package id.artivisi.tawqi.provision;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.validation.annotation.Validated;

/**
 * Bound only with the {@code provision} profile. {@code file}: YAML with a {@code provision} root
 * ({@link ProvisionFile}). {@code credentialsFile}: where new API keys and webhook secrets are
 * written once (0600); must not exist.
 */
@Profile("provision")
@Validated
@ConfigurationProperties(prefix = "tawqi.provision")
public record ProvisionProperties(@NotBlank String file, @NotBlank String credentialsFile) {
}
