package id.artivisi.tawqi.security;

import static id.artivisi.tawqi.support.Fixtures.BOX_RIGHT;
import static org.assertj.core.api.Assertions.assertThat;

import id.artivisi.tawqi.domain.Document;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.domain.WorkflowType;
import id.artivisi.tawqi.service.Commands;
import id.artivisi.tawqi.service.SigningService;
import id.artivisi.tawqi.support.Fixtures;
import java.net.URI;
import java.net.http.HttpRequest;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/** DAST of the public verify host: the internet-facing surface. */
@TestPropertySource(properties = {
        "tawqi.hosts.verify=" + ZapDastTestBase.TARGET_HOST,
        "tawqi.hosts.verify-base-url=http://" + ZapDastTestBase.TARGET_HOST + "/d/",
        "tawqi.hosts.sign=sign.dast.local",
        "tawqi.hosts.sign-base-url=http://sign.dast.local/"})
class VerifyHostDastTest extends ZapDastTestBase {

    @Autowired
    private Fixtures fixtures;
    @Autowired
    private SigningService signingService;

    @Test
    void verifyHostHasNoHighOrMediumFindings() throws Exception {
        String type = fixtures.documentType("SURAT_PENGANTAR_MAGANG", "Surat Pengantar Magang");
        Signer signer = fixtures.activePersonalSigner("Dr. Ahmad Fauzi", "Ketua Program Studi SI", Set.of(type));
        Document valid = signed(type, signer);
        Document revoked = signingService.revoke(signed(type, signer).getId(), "Diterbitkan ulang", "dast", "127.0.0.1");

        for (String path : List.of("/d/" + valid.getVerificationToken(), "/d/" + revoked.getVerificationToken(),
                "/d/" + valid.getVerificationToken() + "/dokumen.pdf", "/d/" + "x".repeat(22),
                "/verify", "/crl", "/ca.pem", "/css/tawqi.css", "/api/v1/documents", "/nonexistent")) {
            int status = send(HttpRequest.newBuilder(URI.create(target(path))).GET()).statusCode();
            assertThat(status).as(path).isLessThan(500);
        }
        spider(target("/verify"));
        activeScan(target("/"));

        assertNoFailingAlerts("verify-host");
    }

    private Document signed(String type, Signer signer) {
        var cmd = new Commands.Submit("dast:" + UUID.randomUUID(), type, "Surat Pengantar Magang",
                new Commands.Subject("Aisyah", "2021110001", "NIM"), LocalDate.of(2026, 11, 26),
                List.of(new Commands.SignerAssignment(signer.getUsername(), BOX_RIGHT, null)),
                WorkflowType.SINGLE, "https://client.dast.local/cb", "surat.pdf", Fixtures.pdf(1));
        Document doc = signingService.submit(cmd, null, "dast", "127.0.0.1").document();
        return signingService.sign(doc.getId(), signer.getUsername(), SigningService.READ_STATEMENT, "127.0.0.1");
    }
}
