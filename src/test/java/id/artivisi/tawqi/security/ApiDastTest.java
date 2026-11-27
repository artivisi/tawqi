package id.artivisi.tawqi.security;

import static org.assertj.core.api.Assertions.assertThat;

import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.service.ApiClientService;
import id.artivisi.tawqi.support.Fixtures;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/** DAST of the REST API on the sign host, authenticated with an API key. */
@TestPropertySource(properties = {
        "tawqi.hosts.sign=" + ZapDastTestBase.TARGET_HOST,
        "tawqi.hosts.sign-base-url=http://" + ZapDastTestBase.TARGET_HOST + "/",
        "tawqi.hosts.verify=verify.dast.local",
        "tawqi.hosts.verify-base-url=https://verify.dast.local/d/"})
class ApiDastTest extends ZapDastTestBase {

    private static final String BOUNDARY = "----tawqi-dast";

    @Autowired
    private Fixtures fixtures;
    @Autowired
    private ApiClientService apiClientService;

    @Test
    void apiHasNoHighOrMediumFindings() throws Exception {
        String type = fixtures.documentType("SURAT_AKTIF_KULIAH", "Surat Keterangan Aktif Kuliah");
        Signer personal = fixtures.activePersonalSigner("Dr. Siti Aminah", "Wakil Ketua I", Set.of(type));
        Signer kiosk = fixtures.activeInstitutionalSigner("Layanan Akademik Mandiri", "Bagian Akademik", Set.of(type));
        String key = apiClientService.create("dast-" + UUID.randomUUID().toString().substring(0, 8), Set.of(type),
                Set.of(personal.getUsername(), kiosk.getUsername()), "dast").apiKey();
        String box = "{\"page\":-1,\"x\":380,\"y\":90,\"width\":180,\"height\":70}";
        String subject = "{\"name\":\"Aisyah\",\"identifier\":\"2021110001\",\"identifierLabel\":\"NIM\"}";

        HttpResponse<String> submitted = send(multipart("/api/v1/documents", key, """
                {"externalReference":"dast:%s","documentType":"%s","title":"Surat","subject":%s,
                 "issueDate":"2026-11-26","signers":[{"username":"%s","signaturePlacement":%s}],
                 "workflow":"SINGLE","callbackUrl":"https://client.dast.local/cb"}"""
                .formatted(UUID.randomUUID(), type, subject, personal.getUsername(), box)));
        assertThat(submitted.statusCode()).isEqualTo(201);
        String id = field(submitted.body(), "id");

        HttpResponse<String> signNow = send(multipart("/api/v1/documents/sign-now", key, """
                {"externalReference":"dast:%s","documentType":"%s","title":"Surat","subject":%s,
                 "issueDate":"2026-11-26","institutionalKey":"%s","requestedBy":{"user":"2021110001","unit":"kiosk-01"},
                 "signaturePlacement":%s}""".formatted(UUID.randomUUID(), type, subject, kiosk.getUsername(), box)));
        assertThat(signNow.statusCode()).isEqualTo(201);
        String signedId = signNow.headers().firstValue("X-Tawqi-Document-Id").orElseThrow();

        send(get("/api/v1/documents/" + id, key));
        send(get("/api/v1/documents/" + signedId + "/signed.pdf", key));
        send(get("/api/v1/documents/" + UUID.randomUUID(), key));
        send(get("/api/v1/documents/" + id, "tq_invalid"));
        send(HttpRequest.newBuilder(URI.create(target("/api/v1/documents/" + id))).GET());
        assertThat(send(HttpRequest.newBuilder(URI.create(target("/api/v1/documents/" + signedId + "/revoke")))
                .header("X-API-Key", key).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"reason\":\"DAST\"}"))).statusCode()).isEqualTo(200);

        activeScan(target("/api/v1/"));

        assertNoFailingAlerts("api");
    }

    private HttpRequest.Builder get(String path, String key) {
        return HttpRequest.newBuilder(URI.create(target(path))).header("X-API-Key", key).GET();
    }

    private HttpRequest.Builder multipart(String path, String key, String metadata) throws Exception {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"metadata\"\r\n"
                + "Content-Type: application/json\r\n\r\n" + metadata + "\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"surat.pdf\"\r\n"
                + "Content-Type: application/pdf\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(Fixtures.pdf(1));
        body.write(("\r\n--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return HttpRequest.newBuilder(URI.create(target(path)))
                .header("X-API-Key", key)
                .header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()));
    }

    private static String field(String json, String name) {
        Matcher m = Pattern.compile("\"" + name + "\":\"([^\"]+)\"").matcher(json);
        assertThat(m.find()).as(name + " in " + json).isTrue();
        return m.group(1);
    }
}
