package id.artivisi.tawqi.sandbox;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.validation.annotation.Validated;

/**
 * Bound only with the {@code sandbox} profile (the properties scan honours @Profile).
 * {@code pack}: path of the sandbox pack YAML file, loaded on the first start.
 * {@code setUpOpenBao}: Tawqi sets up PKI and Transit itself in a dev-mode OpenBao it holds the
 * root token of; false when the OpenBao was set up by the scripts and Tawqi has only its AppRole.
 */
@Profile("sandbox")
@Validated
@ConfigurationProperties(prefix = "tawqi.sandbox")
public record SandboxProperties(@NotBlank String pack, @NotNull Boolean setUpOpenBao) {
}
