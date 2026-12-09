package id.artivisi.tawqi;

import id.artivisi.tawqi.support.WebhookReceiver;
import java.io.IOException;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

/**
 * Shared containers: PostgreSQL, OpenBao, an OIDC provider for portal login, and Mailpit.
 * OpenBao is bootstrapped with the same scripts as dev and production
 * (docker/openbao), and the application authenticates with the installation's AppRole,
 * so tests run under the per-institution policy.
 */
@Profile("test")
@Configuration
public class TawqiTestConfig {

    public static final String ROOT_TOKEN = "test-root-token";
    public static final String INSTITUTION_CODE = "test";
    public static final String OTHER_INSTITUTION_CODE = "other";

    public static final GenericContainer<?> OPENBAO;
    /** Stands in for Google: an OIDC provider whose login form takes any subject and the claims as JSON. */
    public static final GenericContainer<?> OIDC;
    /** SMTP server with an HTTP API to read what Tawqi sent. */
    public static final GenericContainer<?> MAILPIT;

    static {
        // Before the application context: Tawqi's webhook client trusts the receiver's certificate.
        WebhookReceiver.start();

        OPENBAO = new GenericContainer<>("openbao/openbao:2.7.3")
                .withEnv("BAO_DEV_ROOT_TOKEN_ID", ROOT_TOKEN)
                // For the bootstrap scripts run inside the container.
                .withEnv("BAO_ADDR", "http://127.0.0.1:8200")
                .withEnv("BAO_TOKEN", ROOT_TOKEN)
                .withExposedPorts(8200)
                .waitingFor(Wait.forHttp("/v1/sys/health").forStatusCode(200))
                .withCopyFileToContainer(MountableFile.forHostPath("docker/openbao/"), "/openbao/scripts/");
        OPENBAO.start();

        bao("sh", "/openbao/scripts/dev-init.sh", INSTITUTION_CODE, "Institut Uji", "verify.test.local");
        // Second institution on the same cluster, for isolation tests.
        bao("sh", "/openbao/scripts/institution.sh", "csr", OTHER_INSTITUTION_CODE, "Institut Lain", "/tmp/other.csr");
        bao("sh", "/openbao/scripts/root-ca.sh", "sign", "/tmp/other.csr", "/tmp/other.pem");
        bao("sh", "/openbao/scripts/institution.sh", "import", OTHER_INSTITUTION_CODE, "Institut Lain",
                "/tmp/other.pem", "verify.other.local");

        String roleId = bao("bao", "read", "-field=role_id",
                "auth/approle/role/tawqi-" + INSTITUTION_CODE + "/role-id");
        String secretId = bao("bao", "write", "-f", "-field=secret_id",
                "auth/approle/role/tawqi-" + INSTITUTION_CODE + "/secret-id");

        System.setProperty("spring.cloud.vault.uri", openBaoUri());
        System.setProperty("spring.cloud.vault.authentication", "APPROLE");
        System.setProperty("spring.cloud.vault.app-role.role-id", roleId);
        System.setProperty("spring.cloud.vault.app-role.secret-id", secretId);
        System.setProperty("spring.cloud.vault.enabled", "true");

        OIDC = new GenericContainer<>("ghcr.io/navikt/mock-oauth2-server:2.1.10")
                .withEnv("JSON_CONFIG", "{\"interactiveLogin\":true}")
                .withExposedPorts(8080)
                .waitingFor(Wait.forHttp("/default/.well-known/openid-configuration").forStatusCode(200));
        OIDC.start();
        System.setProperty("spring.security.oauth2.client.provider.google.issuer-uri", oidcIssuer());

        MAILPIT = new GenericContainer<>("axllent/mailpit:v1.27")
                .withExposedPorts(1025, 8025)
                // Reverse DNS of the Docker gateway address times out after 10 s per message.
                .withEnv("MP_SMTP_DISABLE_RDNS", "true")
                .waitingFor(Wait.forHttp("/api/v1/info").forPort(8025).forStatusCode(200));
        MAILPIT.start();
        System.setProperty("test.mailpit.port", String.valueOf(MAILPIT.getMappedPort(1025)));
    }

    /** Issuer as both the browser and Tawqi reach it. */
    public static String oidcIssuer() {
        return "http://" + OIDC.getHost() + ":" + OIDC.getMappedPort(8080) + "/default";
    }

    public static String mailpitApi() {
        return "http://" + MAILPIT.getHost() + ":" + MAILPIT.getMappedPort(8025) + "/api/v1";
    }

    public static String openBaoUri() {
        return "http://" + OPENBAO.getHost() + ":" + OPENBAO.getMappedPort(8200);
    }

    /** Runs a command in the OpenBao container as root and returns stdout; fails on non-zero exit. */
    public static String bao(String... command) {
        try {
            ExecResult result = OPENBAO.execInContainer(command);
            if (result.getExitCode() != 0) {
                throw new IllegalStateException("OpenBao command failed (" + result.getExitCode() + "): "
                        + String.join(" ", command) + "\n" + result.getStdout() + result.getStderr());
            }
            return result.getStdout().trim();
        } catch (IOException e) {
            throw new IllegalStateException("OpenBao command failed: " + String.join(" ", command), e);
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
