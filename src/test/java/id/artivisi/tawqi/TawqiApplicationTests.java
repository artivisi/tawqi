package id.artivisi.tawqi;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.actuate.endpoint.CompositeHealthDescriptor;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TawqiTestConfig.class)
@ActiveProfiles("test")
class TawqiApplicationTests {

    @Autowired
    private ApplicationContext context;
    @Autowired
    private HealthEndpoint healthEndpoint;

    @Test
    void contextLoads() {
    }

    /** Spring Boot's default in-memory user would log a generated password at startup. */
    @Test
    void noDefaultInMemoryUser() {
        assertThat(context.getBeanNamesForType(UserDetailsService.class)).isEmpty();
    }

    /** Readiness covers the database and OpenBao (deploy.yml checks it after a restart). */
    @Test
    void readinessIncludesDatabaseAndOpenBao() {
        var readiness = (CompositeHealthDescriptor) healthEndpoint.healthForPath("readiness");
        assertThat(readiness.getStatus()).isEqualTo(Status.UP);
        assertThat(readiness.getComponents()).containsOnlyKeys("readinessState", "db", "openbao");
        assertThat(readiness.getComponents().get("openbao").getStatus()).isEqualTo(Status.UP);
        assertThat(context.containsBean("vaultHealthIndicator")).isFalse();
    }
}
