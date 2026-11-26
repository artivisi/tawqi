package id.artivisi.tawqi.config;

import java.util.Map;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;
import org.springframework.vault.core.VaultOperations;

/**
 * Health component {@code openbao}: UP when OpenBao is initialised and unsealed. Part of the
 * readiness group, so a sealed OpenBao makes the installation not ready (signing fails).
 * Replaces Spring Cloud Vault's indicator, which cannot parse OpenBao's sys/health response
 * (fields it maps to primitives are absent, and Jackson 3 rejects null for primitives).
 */
@Component("openbaoHealthIndicator")
public class OpenBaoHealthIndicator implements HealthIndicator {

    // Status codes forced to 200 so the body is always returned and the state read from it.
    private static final String PATH = "sys/health?standbyok=true&sealedcode=200&uninitcode=200";

    private final VaultOperations openBao;

    public OpenBaoHealthIndicator(VaultOperations openBao) {
        this.openBao = openBao;
    }

    @Override
    public Health health() {
        Map<?, ?> body = openBao.doWithVault(rest -> rest.getForObject(PATH, Map.class));
        if (body == null) {
            return Health.down().withDetail("error", "empty sys/health response").build();
        }
        boolean initialized = Boolean.TRUE.equals(body.get("initialized"));
        boolean sealed = !Boolean.FALSE.equals(body.get("sealed"));
        Health.Builder builder = initialized && !sealed ? Health.up() : Health.down();
        return builder
                .withDetail("initialized", initialized)
                .withDetail("sealed", sealed)
                .withDetail("version", String.valueOf(body.get("version")))
                .build();
    }
}
