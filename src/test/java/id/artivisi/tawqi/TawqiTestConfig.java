package id.artivisi.tawqi;

import id.artivisi.tawqi.support.WebhookReceiver;
import java.io.IOException;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;
import org.testcontainers.vault.VaultContainer;

/**
 * Shared containers. Vault is bootstrapped with the same scripts as dev and production
 * (docker/vault), and the application authenticates with the installation's AppRole,
 * so tests run under the per-institution policy.
 */
@Configuration
public class TawqiTestConfig {

    public static final String VAULT_ROOT_TOKEN = "test-root-token";
    public static final String INSTITUTION_CODE = "test";
    public static final String OTHER_INSTITUTION_CODE = "other";

    public static final VaultContainer<?> VAULT;

    static {
        // Before the application context: Tawqi's webhook client trusts the receiver's certificate.
        WebhookReceiver.start();

        VAULT = new VaultContainer<>("hashicorp/vault:1.17.6")
                .withVaultToken(VAULT_ROOT_TOKEN)
                .withEnv("VAULT_ADDR", "http://127.0.0.1:8200")
                .withCopyFileToContainer(MountableFile.forHostPath("docker/vault/"), "/vault/scripts/");
        VAULT.start();

        vault("sh", "/vault/scripts/dev-init.sh", INSTITUTION_CODE, "Institut Uji", "verify.test.local");
        // Second institution on the same cluster, for isolation tests.
        vault("sh", "/vault/scripts/institution.sh", "csr", OTHER_INSTITUTION_CODE, "Institut Lain", "/tmp/other.csr");
        vault("sh", "/vault/scripts/root-ca.sh", "sign", "/tmp/other.csr", "/tmp/other.pem");
        vault("sh", "/vault/scripts/institution.sh", "import", OTHER_INSTITUTION_CODE, "Institut Lain",
                "/tmp/other.pem", "verify.other.local");

        String roleId = vault("vault", "read", "-field=role_id",
                "auth/approle/role/tawqi-" + INSTITUTION_CODE + "/role-id");
        String secretId = vault("vault", "write", "-f", "-field=secret_id",
                "auth/approle/role/tawqi-" + INSTITUTION_CODE + "/secret-id");

        System.setProperty("spring.cloud.vault.uri", vaultUri());
        System.setProperty("spring.cloud.vault.authentication", "APPROLE");
        System.setProperty("spring.cloud.vault.app-role.role-id", roleId);
        System.setProperty("spring.cloud.vault.app-role.secret-id", secretId);
        System.setProperty("spring.cloud.vault.enabled", "true");
    }

    public static String vaultUri() {
        return "http://" + VAULT.getHost() + ":" + VAULT.getFirstMappedPort();
    }

    /** Runs a command in the Vault container as root and returns stdout; fails on non-zero exit. */
    public static String vault(String... command) {
        try {
            ExecResult result = VAULT.execInContainer(command);
            if (result.getExitCode() != 0) {
                throw new IllegalStateException("Vault command failed (" + result.getExitCode() + "): "
                        + String.join(" ", command) + "\n" + result.getStdout() + result.getStderr());
            }
            return result.getStdout().trim();
        } catch (IOException e) {
            throw new IllegalStateException("Vault command failed: " + String.join(" ", command), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted: " + String.join(" ", command), e);
        }
    }

    @Bean
    @ServiceConnection
    public PostgreSQLContainer<?> postgresContainer() {
        return new PostgreSQLContainer<>("postgres:17");
    }
}
