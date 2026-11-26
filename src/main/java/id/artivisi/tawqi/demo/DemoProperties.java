package id.artivisi.tawqi.demo;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.validation.annotation.Validated;

/**
 * Bound only with the {@code demo} profile (the properties scan honours @Profile). {@code pack}: seed pack under classpath:demo/.
 * {@code credentialsFile}: where the API keys and webhook secrets are written once; must not exist.
 */
@Profile("demo")
@Validated
@ConfigurationProperties(prefix = "tawqi.demo")
public record DemoProperties(@NotBlank String pack, @NotBlank String credentialsFile) {
}
