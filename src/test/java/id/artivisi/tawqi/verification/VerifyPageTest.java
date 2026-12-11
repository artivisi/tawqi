package id.artivisi.tawqi.verification;

import static id.artivisi.tawqi.support.Fixtures.BOX_RIGHT;
import static org.assertj.core.api.Assertions.assertThat;

import id.artivisi.tawqi.TawqiTestConfig;
import id.artivisi.tawqi.domain.Document;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.domain.WorkflowType;
import id.artivisi.tawqi.service.Commands;
import id.artivisi.tawqi.service.SigningService;
import id.artivisi.tawqi.support.Fixtures;
import id.artivisi.tawqi.support.Http;
import java.io.ByteArrayInputStream;
import java.security.cert.CertificateFactory;
import java.security.cert.X509CRL;
import java.security.cert.X509Certificate;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/** Public verify host over HTTP: page content per status, PDF, upload check, CRL, routing, headers. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TawqiTestConfig.class)
@ActiveProfiles("test")
class VerifyPageTest {

    @LocalServerPort
    private int port;
    @Autowired
    private Fixtures fixtures;
    @Autowired
    private SigningService signingService;

    private RestClient verify;
    private Signer kaprodi;
    private String letterType;

    @BeforeEach
    void setUp() {
        verify = Http.client(port, "verify.test.local");
        letterType = fixtures.documentType("SURAT_PENGANTAR_MAGANG", "Surat Pengantar Magang");
        kaprodi = fixtures.activePersonalSigner("Dr. Ahmad Fauzi, M.Kom.", "Ketua Program Studi SI", Set.of(letterType));
    }

    @Test
    void signedDocumentShowsFieldsToCompareWithPaper() {
        Document doc = signed();
        ResponseEntity<String> page = get("/d/" + doc.getVerificationToken());

        assertThat(page.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(page.getBody())
                .contains("data-status=\"valid\"", "Sah")
                .contains("Surat Pengantar Magang", doc.getDocumentCode(), "Aisyah", "NIM", "2021110001")
                .contains("26 November 2026")
                .contains("Dr. Ahmad Fauzi, M.Kom.", "Ketua Program Studi SI", "WIB")
                .contains("/d/" + doc.getVerificationToken() + "/dokumen.pdf")
                .contains("Institut Uji", "verify.test.local");
        assertThat(page.getHeaders().getFirst("Content-Security-Policy")).contains("default-src 'none'");
        assertThat(page.getHeaders().getFirst("Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(page.getHeaders().getFirst("X-Frame-Options")).isEqualTo("DENY");
    }

    @Test
    void revokedDocumentShowsDateAndReason() {
        Document doc = signed();
        signingService.revoke(doc.getId(), "Diterbitkan ulang karena salah nama perusahaan", "siakad", "10.0.0.1");

        ResponseEntity<String> page = get("/d/" + doc.getVerificationToken());

        assertThat(page.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(page.getBody()).contains("data-status=\"revoked\"", "Dicabut",
                "Diterbitkan ulang karena salah nama perusahaan").doesNotContain("data-status=\"valid\"");
    }

    @Test
    void unknownAndUnissuedTokensAreNotFound() {
        assertThat(get("/d/" + "A".repeat(22)).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(get("/d/not-a-token").getBody()).contains("data-status=\"not-found\"", "Tidak ditemukan");

        Document pending = submit();
        ResponseEntity<String> page = get("/d/" + pending.getVerificationToken());
        assertThat(page.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(page.getBody()).doesNotContain("Aisyah");
        assertThat(verify.get().uri("/d/" + pending.getVerificationToken() + "/dokumen.pdf")
                .retrieve().toBodilessEntity().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void documentCodeDoesNotResolve() {
        Document doc = signed();
        assertThat(get("/d/" + doc.getDocumentCode()).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void originalPdfIsServedInline() {
        Document doc = signed();
        ResponseEntity<byte[]> pdf = verify.get().uri("/d/" + doc.getVerificationToken() + "/dokumen.pdf")
                .retrieve().toEntity(byte[].class);

        assertThat(pdf.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(pdf.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PDF);
        assertThat(pdf.getHeaders().getContentDisposition().getType()).isEqualTo("inline");
        assertThat(pdf.getBody()).isEqualTo(signingService.signedPdf(doc));
    }

    @Test
    void uploadOfIssuedPdfRedirectsToItsPage() {
        Document doc = signed();
        ResponseEntity<String> response = upload(signingService.signedPdf(doc));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FOUND);
        assertThat(response.getHeaders().getLocation().getPath()).isEqualTo("/d/" + doc.getVerificationToken());
    }

    @Test
    void uploadOfModifiedOrUnsignedPdfExplainsWhy() {
        byte[] pdf = signingService.signedPdf(signed());
        byte[] tampered = Arrays.copyOf(pdf, pdf.length + 3);
        tampered[pdf.length] = '%';
        tampered[pdf.length + 1] = 'x';
        tampered[pdf.length + 2] = '\n';

        assertThat(upload(tampered).getBody()).contains("data-status=\"invalid\"", "diubah setelah ditandatangani");
        assertThat(upload(Fixtures.pdf(1)).getBody()).contains("tidak memiliki tanda tangan elektronik");
        assertThat(upload("bukan pdf".getBytes()).getBody()).contains("tidak dapat dibaca sebagai PDF");
    }

    @Test
    void crlAndCaCertificateArePublished() throws Exception {
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        ResponseEntity<byte[]> crl = verify.get().uri("/crl").retrieve().toEntity(byte[].class);
        assertThat(crl.getStatusCode()).isEqualTo(HttpStatus.OK);
        X509CRL parsed = (X509CRL) cf.generateCRL(new ByteArrayInputStream(crl.getBody()));
        assertThat(parsed.getIssuerX500Principal().getName()).contains("Institut Uji");

        ResponseEntity<byte[]> ca = verify.get().uri("/ca.pem").retrieve().toEntity(byte[].class);
        X509Certificate caCert = (X509Certificate) cf.generateCertificate(new ByteArrayInputStream(ca.getBody()));
        assertThat(caCert.getSubjectX500Principal()).isEqualTo(parsed.getIssuerX500Principal());
    }

    @Test
    void publicPagesAreNotServedOnSignHost() {
        Document doc = signed();
        RestClient sign = Http.client(port, "sign.test.local");
        assertThat(sign.get().uri("/d/" + doc.getVerificationToken()).retrieve().toBodilessEntity().getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(sign.get().uri("/verify").retrieve().toBodilessEntity().getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    // ------------------------------------------------------------------ helpers

    private ResponseEntity<String> get(String path) {
        return verify.get().uri(path).retrieve().toEntity(String.class);
    }

    /** POST /verify with the CSRF token and session from the form page. */
    private ResponseEntity<String> upload(byte[] content) {
        ResponseEntity<String> form = get("/verify");
        Matcher m = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"").matcher(form.getBody());
        assertThat(m.find()).as("CSRF token on the upload form").isTrue();
        String setCookie = form.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        // Lax: the portal's Google login and email links need the cookie on top-level navigation.
        assertThat(setCookie).contains("SameSite=Lax", "HttpOnly");
        String cookie = setCookie.split(";")[0];

        HttpHeaders pdfHeaders = new HttpHeaders();
        pdfHeaders.setContentType(MediaType.APPLICATION_PDF);
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("_csrf", m.group(1));
        body.add("file", new HttpEntity<>(new ByteArrayResource(content) {
            @Override
            public String getFilename() {
                return "dokumen.pdf";
            }
        }, pdfHeaders));
        return verify.post().uri("/verify")
                .header(HttpHeaders.COOKIE, cookie)
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(body)
                .retrieve().toEntity(String.class);
    }

    private Document submit() {
        var cmd = new Commands.Submit("siakad:surat:" + UUID.randomUUID(), letterType,
                "Surat Pengantar Magang - PT Contoh", new Commands.Subject("Aisyah", "2021110001", "NIM"),
                LocalDate.of(2026, 11, 26), List.of(new Commands.SignerAssignment(kaprodi.getUsername(), BOX_RIGHT, null)),
                WorkflowType.SINGLE, "https://siakad.test.local/cb", "surat.pdf", Fixtures.pdf(1));
        return signingService.submit(cmd, null, "siakad", "10.0.0.1").document();
    }

    private Document signed() {
        return signingService.sign(submit().getId(), kaprodi.getUsername(), SigningService.READ_STATEMENT, "10.0.0.2");
    }
}
