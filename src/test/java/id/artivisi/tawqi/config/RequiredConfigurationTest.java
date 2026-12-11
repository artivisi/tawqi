package id.artivisi.tawqi.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.context.annotation.Configuration;

/**
 * Binding of {@link TawqiProperties} only; no infrastructure involved.
 * docs/deployment.md: every installation-specific property is required.
 */
class RequiredConfigurationTest {

    private static final List<String> COMPLETE = List.of(
            "tawqi.institution.name=STMIK Tazkia",
            "tawqi.institution.code=stmik",
            "tawqi.institution.time-zone=Asia/Jakarta",
            "tawqi.hosts.sign=sign.stmik.tazkia.ac.id",
            "tawqi.hosts.verify=verify.stmik.tazkia.ac.id",
            "tawqi.hosts.verify-base-url=https://verify.stmik.tazkia.ac.id/d/",
            "tawqi.hosts.sign-base-url=https://sign.stmik.tazkia.ac.id/",
            "tawqi.storage.path=/var/lib/tawqi/stmik",
            "tawqi.openbao.pki-mount=pki-stmik",
            "tawqi.openbao.transit-mount=transit-stmik",
            "tawqi.openbao.transit-key-prefix=signer-",
            "tawqi.openbao.webhook-secret-key=webhook-secrets",
            "tawqi.openbao.totp-secret-key=totp-secrets",
            "tawqi.signing.document-code-prefix=STMIK",
            "tawqi.webhook.timeout-seconds=10",
            "tawqi.webhook.retry-count=3",
            "tawqi.webhook.retry-delay-seconds=30",
            "tawqi.webhook.allow-http-callbacks=false",
            "tawqi.portal.allowed-email-domains=tazkia.ac.id,stmik.tazkia.ac.id",
            "tawqi.portal.totp-issuer=Tanda Tangan STMIK Tazkia",
            "tawqi.portal.totp-max-failures=5",
            "tawqi.portal.totp-lockout-minutes=15",
            "tawqi.portal.admin-token-max-hours=24",
            "tawqi.portal.signer-management=local",
            "tawqi.portal.sso.name=Google",
            "tawqi.portal.sso.domain-claim=hd",
            "tawqi.mail.from=noreply@tazkia.ac.id",
            "tawqi.mail.security-notice-recipients=it@tazkia.ac.id,sdm@tazkia.ac.id",
            "tawqi.mail.poll-seconds=15",
            "tawqi.mail.retry-count=5",
            "tawqi.mail.retry-delay-seconds=60",
            "tawqi.branding.primary-color=#194189",
            "tawqi.branding.accent-color=#ee7b1d",
            "tawqi.branding.logo=docker/branding/tawqi.svg");

    @Configuration
    @EnableConfigurationProperties(TawqiProperties.class)
    static class PropertiesOnly {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
            .withUserConfiguration(PropertiesOnly.class);

    @Test
    void completeConfigurationBinds() {
        runner.withPropertyValues(COMPLETE.toArray(String[]::new)).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx.getBean(TawqiProperties.class).institution().name()).isEqualTo("STMIK Tazkia");
        });
    }

    @Test
    void everyPropertyIsRequired() {
        for (String entry : COMPLETE) {
            String key = entry.substring(0, entry.indexOf('='));
            List<String> without = new ArrayList<>(COMPLETE);
            without.remove(entry);
            runner.withPropertyValues(without.toArray(String[]::new)).run(ctx -> {
                assertThat(ctx).as("startup without " + key).hasFailed();
                // Names the leaf property, or its group when the whole group is absent.
                String[] parts = key.split("\\.");
                String parent = String.join(".", Arrays.copyOfRange(parts, 1, parts.length - 1));
                assertThat(rootMessage(ctx.getStartupFailure())).as(key)
                        .containsAnyOf("field '" + parent + "." + lastSegment(key) + "'", "field '" + parent + "'");
            });
        }
    }

    @Test
    void signBaseUrlMustPointToSignHost() {
        List<String> props = new ArrayList<>(COMPLETE);
        props.replaceAll(p -> p.startsWith("tawqi.hosts.sign-base-url=")
                ? "tawqi.hosts.sign-base-url=https://sign.example.ac.id/" : p);
        runner.withPropertyValues(props.toArray(String[]::new)).run(ctx -> {
            assertThat(ctx).hasFailed();
            assertThat(rootMessage(ctx.getStartupFailure())).contains("must point to tawqi.hosts.sign");
        });
    }

    @Test
    void verifyBaseUrlMustPointToVerifyHost() {
        List<String> props = new ArrayList<>(COMPLETE);
        props.replaceAll(p -> p.startsWith("tawqi.hosts.verify-base-url=")
                ? "tawqi.hosts.verify-base-url=https://verify.example.ac.id/d/" : p);
        runner.withPropertyValues(props.toArray(String[]::new)).run(ctx -> {
            assertThat(ctx).hasFailed();
            assertThat(rootMessage(ctx.getStartupFailure())).contains("must point to tawqi.hosts.verify");
        });
    }

    @Test
    void brandingIsRefusedWhenUnreadable() {
        assertRefused("tawqi.branding.primary-color=#f0c040", "must give white text a contrast of at least 4.5:1");
        assertRefused("tawqi.branding.accent-color=#203040", "must give a contrast of at least 4.5:1 on the header");
        assertRefused("tawqi.branding.logo=docker/branding/missing.svg", "must be a readable .svg or .png file");
        assertRefused("tawqi.branding.logo=docker/docker-compose.yml", "must be a readable .svg or .png file");
    }

    private void assertRefused(String replacement, String message) {
        String key = replacement.substring(0, replacement.indexOf('=') + 1);
        List<String> props = new ArrayList<>(COMPLETE);
        props.replaceAll(p -> p.startsWith(key) ? replacement : p);
        runner.withPropertyValues(props.toArray(String[]::new)).run(ctx -> {
            assertThat(ctx).as(replacement).hasFailed();
            assertThat(rootMessage(ctx.getStartupFailure())).as(replacement).contains(message);
        });
    }

    private static String lastSegment(String key) {
        // Binding errors report the Java property name: verify-base-url -> verifyBaseUrl
        String seg = key.substring(key.lastIndexOf('.') + 1);
        StringBuilder out = new StringBuilder();
        boolean upper = false;
        for (char c : seg.toCharArray()) {
            if (c == '-') {
                upper = true;
            } else {
                out.append(upper ? Character.toUpperCase(c) : c);
                upper = false;
            }
        }
        return out.toString();
    }

    private static String rootMessage(Throwable t) {
        StringBuilder sb = new StringBuilder();
        for (Throwable c = t; c != null; c = c.getCause()) {
            sb.append(c.getMessage()).append('\n');
        }
        return sb.toString();
    }
}
