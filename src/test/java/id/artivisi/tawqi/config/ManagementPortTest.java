package id.artivisi.tawqi.config;

import static org.assertj.core.api.Assertions.assertThat;

import id.artivisi.tawqi.TawqiTestConfig;
import id.artivisi.tawqi.support.Http;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * Production layout: actuator on its own port. deploy.yml polls liveness and readiness there
 * without credentials, so neither may be answered with the portal's login redirect.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"management.server.port=0", "management.server.address=127.0.0.1"})
@Import(TawqiTestConfig.class)
@ActiveProfiles("test")
class ManagementPortTest {

    @LocalManagementPort
    private int managementPort;

    @Test
    void livenessAndReadinessAreOpenOnTheManagementPort() {
        var client = Http.client(managementPort, "127.0.0.1");
        for (String path : new String[] {"/actuator/health/liveness", "/actuator/health/readiness"}) {
            var response = client.get().uri(path).retrieve().toEntity(String.class);
            assertThat(response.getStatusCode().value()).as(path).isEqualTo(200);
            assertThat(response.getBody()).as(path).contains("\"status\":\"UP\"");
        }
    }
}
