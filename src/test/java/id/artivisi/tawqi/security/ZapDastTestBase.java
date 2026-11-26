package id.artivisi.tawqi.security;

import static org.assertj.core.api.Assertions.assertThat;

import id.artivisi.tawqi.TawqiTestConfig;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.TestInstance;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.Testcontainers;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.zaproxy.clientapi.core.ApiResponse;
import org.zaproxy.clientapi.core.ApiResponseElement;
import org.zaproxy.clientapi.core.ApiResponseList;
import org.zaproxy.clientapi.core.ApiResponseSet;
import org.zaproxy.clientapi.core.ClientApi;
import org.zaproxy.clientapi.core.ClientApiException;

/**
 * OWASP ZAP in a container, scanning the embedded server through {@code host.testcontainers.internal}.
 * Subclasses make that name the host under test (verify or sign) with {@code @TestPropertySource},
 * so scans pass through the real host routing. Traffic is sent through ZAP's proxy to seed the
 * site tree, then spidered, passively and actively scanned. Alerts are filtered by .zap/rules.tsv;
 * any remaining High or Medium alert fails. Reports: target/security-reports/.
 *
 * <p>{@code -Ddast.quick=true} caps the active scan at 2 minutes (default 8).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TawqiTestConfig.class)
@ActiveProfiles("test")
@Tag("dast")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
abstract class ZapDastTestBase {

    protected static final String TARGET_HOST = "host.testcontainers.internal";
    protected static final Path REPORTS = Path.of("target", "security-reports");
    private static final int ZAP_PORT = 8080;
    private static final int ACTIVE_SCAN_MINUTES = "true".equals(System.getProperty("dast.quick")) ? 2 : 8;
    private static final Logger log = LoggerFactory.getLogger(ZapDastTestBase.class);

    @LocalServerPort
    protected int port;

    protected GenericContainer<?> zap;
    protected ClientApi api;
    protected HttpClient proxied;

    @BeforeAll
    void startZap() throws Exception {
        Files.createDirectories(REPORTS);
        Testcontainers.exposeHostPorts(port);
        zap = new GenericContainer<>("ghcr.io/zaproxy/zaproxy:stable")
                .withExposedPorts(ZAP_PORT)
                .withCommand("zap.sh", "-daemon", "-host", "0.0.0.0", "-port", String.valueOf(ZAP_PORT),
                        "-config", "api.addrs.addr.name=.*", "-config", "api.addrs.addr.regex=true",
                        "-config", "api.disablekey=true", "-config", "connection.timeoutInSecs=60")
                .waitingFor(Wait.forLogMessage(".*ZAP is now listening.*\\n", 1)
                        .withStartupTimeout(Duration.ofMinutes(5)));
        zap.start();
        api = new ClientApi(zap.getHost(), zap.getMappedPort(ZAP_PORT));
        proxied = HttpClient.newBuilder()
                .proxy(ProxySelector.of(new InetSocketAddress(zap.getHost(), zap.getMappedPort(ZAP_PORT))))
                .connectTimeout(Duration.ofSeconds(30))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        api.core.newSession("tawqi", "true");
    }

    @AfterAll
    void stopZap() {
        if (zap != null) {
            zap.stop();
        }
    }

    protected String target(String path) {
        return "http://" + TARGET_HOST + ":" + port + path;
    }

    /** Sends a request through ZAP so it lands in the site tree with its headers. */
    protected HttpResponse<String> send(HttpRequest.Builder request) throws IOException, InterruptedException {
        return proxied.send(request.timeout(Duration.ofSeconds(60)).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    protected void spider(String url) throws ClientApiException, InterruptedException {
        String id = ((ApiResponseElement) api.spider.scan(url, "5", "true", "", "false")).getValue();
        waitFor(() -> progress(api.spider.status(id)), Duration.ofMinutes(3), "spider");
    }

    protected void activeScan(String url) throws ClientApiException, InterruptedException {
        api.ascan.setOptionMaxScanDurationInMins(ACTIVE_SCAN_MINUTES);
        api.ascan.setOptionMaxRuleDurationInMins(1);
        String id = ((ApiResponseElement) api.ascan.scan(url, "true", "false", "", "", "")).getValue();
        waitFor(() -> progress(api.ascan.status(id)), Duration.ofMinutes(ACTIVE_SCAN_MINUTES + 2), "active scan");
    }

    protected void waitForPassiveScan() throws ClientApiException, InterruptedException {
        waitFor(() -> {
            int left = Integer.parseInt(((ApiResponseElement) api.pscan.recordsToScan()).getValue());
            return left == 0 ? 100 : 0;
        }, Duration.ofMinutes(2), "passive scan");
    }

    /** Writes the HTML report and fails on High/Medium alerts not ignored or warned in .zap/rules.tsv. */
    protected void assertNoFailingAlerts(String scanName) throws Exception {
        waitForPassiveScan();
        Files.write(REPORTS.resolve("zap-" + scanName + ".html"), api.core.htmlreport());

        Map<String, String> rules = rules();
        List<String> failing = new ArrayList<>();
        ApiResponseList alerts = (ApiResponseList) api.alert.alerts(target(""), "0", "9999", "");
        for (ApiResponse item : alerts.getItems()) {
            ApiResponseSet a = (ApiResponseSet) item;
            String plugin = a.getStringValue("pluginId");
            String risk = a.getStringValue("risk");
            String line = risk + " [" + plugin + "] " + a.getStringValue("alert") + " at " + a.getStringValue("url");
            String action = rules.get(plugin);
            if ("IGNORE".equals(action)) {
                continue;
            }
            if ("WARN".equals(action) || !(risk.equals("High") || risk.equals("Medium"))) {
                log.warn("ZAP {}: {}", scanName, line);
            } else {
                failing.add(line);
            }
        }
        assertThat(failing).as("ZAP %s alerts (report: %s)", scanName, REPORTS.resolve("zap-" + scanName + ".html"))
                .isEmpty();
    }

    private static Map<String, String> rules() throws IOException {
        Map<String, String> out = new HashMap<>();
        for (String line : Files.readAllLines(Path.of(".zap", "rules.tsv"))) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String[] f = line.split("\t");
            out.put(f[0], f[1]);
        }
        return out;
    }

    private static int progress(ApiResponse status) {
        return Integer.parseInt(((ApiResponseElement) status).getValue());
    }

    private interface Progress {
        int percent() throws ClientApiException;
    }

    private static void waitFor(Progress progress, Duration max, String what)
            throws ClientApiException, InterruptedException {
        Instant deadline = Instant.now().plus(max);
        while (progress.percent() < 100) {
            if (Instant.now().isAfter(deadline)) {
                throw new IllegalStateException("ZAP " + what + " did not finish within " + max);
            }
            Thread.sleep(2_000);
        }
    }
}
