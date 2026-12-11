package id.artivisi.tawqi.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.artivisi.tawqi.TawqiTestConfig;
import id.artivisi.tawqi.service.AdminService;
import id.artivisi.tawqi.service.ApiClientService;
import id.artivisi.tawqi.service.Exceptions.InvalidRequestException;
import id.artivisi.tawqi.service.SignerManagementLock;
import id.artivisi.tawqi.support.Http;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/** Signer management set to external: admin-page changes of holders need an emergency reason and are listed. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "tawqi.portal.signer-management=external")
@Import(TawqiTestConfig.class)
@ActiveProfiles("test")
@SuppressWarnings({"rawtypes", "unchecked"})
class SignerManagementLockTest {

    @LocalServerPort
    private int port;
    @Autowired
    private SignerManagementLock lock;
    @Autowired
    private ApiClientService apiClientService;
    @Autowired
    private AdminService adminService;

    @Test
    void changeNeedsAnEmergencyReasonAndIsListedForReconciliation() {
        Instant start = Instant.now().minusSeconds(5);
        UUID holderId = UUID.randomUUID();
        boolean[] ran = {false};

        assertThat(lock.external()).isTrue();
        assertThatThrownBy(() -> lock.guarded("end", "PositionHolder", holderId, "  ", "admin@test.local", "127.0.0.1",
                () -> ran[0] = true)).isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("emergency reason");
        assertThat(ran[0]).isFalse();

        lock.guarded("end", "PositionHolder", holderId, "Aplikasi tata kelola mati", "admin@test.local", "127.0.0.1",
                () -> ran[0] = true);
        assertThat(ran[0]).isTrue();

        String name = "tata-kelola-" + UUID.randomUUID().toString().substring(0, 8);
        String key = apiClientService.create(name, Set.of(), Set.of(), "test").apiKey();
        apiClientService.grantHolderAdmin(name, "test");
        List<Map> overrides = Http.client(port, "sign.test.local").get()
                .uri("/api/v1/admin/manual-overrides?since={s}", start.toString())
                .header("Authorization", "Bearer " + key).retrieve().body(List.class);
        assertThat(overrides).anySatisfy(o -> {
            assertThat(o).containsEntry("actor", "admin@test.local").containsEntry("change", "end")
                    .containsEntry("entityType", "PositionHolder").containsEntry("entityId", holderId.toString())
                    .containsEntry("reason", "Aplikasi tata kelola mati");
        });
    }
}
