package id.artivisi.tawqi.functional;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static id.artivisi.tawqi.support.Fixtures.BOX_RIGHT;
import static org.assertj.core.api.Assertions.assertThat;

import com.microsoft.playwright.options.FilePayload;
import id.artivisi.tawqi.domain.Document;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.domain.WorkflowType;
import id.artivisi.tawqi.service.Commands;
import id.artivisi.tawqi.service.SigningService;
import id.artivisi.tawqi.support.Fixtures;
import id.artivisi.tawqi.support.Http;
import id.artivisi.tawqi.ui.PlaywrightTestBase;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * docs/manual/03-verifikasi.md, step by step, in a phone-sized browser. Screenshots taken here
 * are the ones the manual shows.
 */
class VerifyFunctionalTest extends PlaywrightTestBase {

    @Autowired
    private Fixtures fixtures;
    @Autowired
    private SigningService signingService;

    private String letterType;
    private Signer kaprodi;

    @BeforeEach
    void setUp() {
        letterType = fixtures.documentType("SURAT_PENGANTAR_MAGANG", "Surat Pengantar Magang");
        kaprodi = fixtures.activePersonalSigner("Dr. Ahmad Fauzi, M.Kom.", "Ketua Program Studi Sistem Informasi",
                Set.of(letterType));
    }

    /** tawqi.branding: colours as a stylesheet and the logo, on both hosts. */
    @Test
    void brandingIsServedOnBothHosts() {
        for (String base : List.of(verifyUrl(""), signUrl(""))) {
            com.microsoft.playwright.Response css = page.navigate(base + "/css/theme.css");
            assertThat(css.status()).isEqualTo(200);
            assertThat(css.headerValue("content-type")).startsWith("text/css");
            assertThat(css.text()).contains("--brand-primary: #1b4a4b;").contains("--brand-accent: #a8874a;");
            com.microsoft.playwright.Response logo = page.navigate(base + "/brand/logo");
            assertThat(logo.status()).isEqualTo(200);
            assertThat(logo.headerValue("content-type")).startsWith("image/svg+xml");
        }
    }

    /** Manual §1: scan the QR code on the document, then compare the page with the paper. */
    @Test
    void scanQrCodeOfValidDocument() {
        Document doc = signed();
        String qrUrl = Fixtures.readQrCode(signingService.signedPdf(doc))
                .replace("https://verify.test.local", verifyUrl(""));

        page.navigate(qrUrl);

        assertThat(page.locator("[data-status=valid] .status-label")).hasText("Sah");
        assertThat(page.locator(".fields")).containsText(doc.getDocumentCode());
        assertThat(page.locator(".fields")).containsText("Aisyah Putri Rahmawati");
        assertThat(page.locator(".fields")).containsText("2021110001");
        assertThat(page.locator(".signers")).containsText("Dr. Ahmad Fauzi, M.Kom.");
        assertThat(page.locator(".signers")).containsText("Ketua Program Studi Sistem Informasi");
        assertThat(page.locator(".site-footer")).containsText("verify.test.local");

        assertThat(page.locator("a.button")).hasAttribute("href", "/d/" + doc.getVerificationToken() + "/dokumen.pdf");
    }

    /** Manual §3, status "Dicabut". */
    @Test
    void revokedDocument() {
        Document doc = signed();
        signingService.revoke(doc.getId(), "Diterbitkan ulang karena nama perusahaan salah", "siakad", "10.0.0.1");

        page.navigate(verifyUrl("/d/" + doc.getVerificationToken()));

        assertThat(page.locator("[data-status=revoked] .status-label")).hasText("Dicabut");
        assertThat(page.locator("[data-status=revoked]")).containsText("Diterbitkan ulang karena nama perusahaan salah");
    }

    /** Manual §3, status "Tidak ditemukan". */
    @Test
    void unknownQrCode() {
        page.navigate(verifyUrl("/d/" + "x".repeat(22)));

        assertThat(page.locator("[data-status=not-found] .status-label")).hasText("Tidak ditemukan");
    }

    /** Manual §2: upload a PDF; an issued PDF opens its document page. */
    @Test
    void uploadIssuedPdf() {
        Document doc = signed();
        page.navigate(verifyUrl("/verify"));

        page.setInputFiles("#file", new FilePayload("surat.pdf", "application/pdf", signingService.signedPdf(doc)));
        page.click("button[type=submit]");

        page.waitForURL("**/d/" + doc.getVerificationToken());
        assertThat(page.locator("[data-status=valid]")).isVisible();
    }

    /** The bare verify host opens the upload check. */
    @Test
    void verifyHostRootOpensTheUploadCheck() {
        page.navigate(verifyUrl("/"));

        page.waitForURL("**/verify");
        assertThat(page.locator("#file")).isVisible();
    }

    /**
     * One jar serves both hosts: only the verify host's root goes to the upload check. The sign
     * host's root stays the portal (a login redirect when signed out), never /verify.
     */
    @Test
    void onlyTheVerifyHostRootRedirectsToTheUploadCheck() {
        var verifyRoot = Http.client(port, VERIFY_HOST).get().uri("/").retrieve().toBodilessEntity();
        assertThat(verifyRoot.getStatusCode().value()).isEqualTo(302);
        assertThat(verifyRoot.getHeaders().getLocation()).hasPath("/verify");

        var signRoot = Http.client(port, SIGN_HOST).get().uri("/").retrieve().toBodilessEntity();
        assertThat(signRoot.getStatusCode().value()).isEqualTo(302);
        assertThat(signRoot.getHeaders().getLocation().getPath()).isEqualTo("/masuk");
    }

    /** Manual §2: a PDF changed after signing is reported as changed. */
    @Test
    void uploadModifiedPdf() {
        byte[] pdf = signingService.signedPdf(signed());
        byte[] modified = Arrays.copyOf(pdf, pdf.length + 3);
        modified[pdf.length] = '%';
        modified[pdf.length + 1] = 'x';
        modified[pdf.length + 2] = '\n';

        page.navigate(verifyUrl("/verify"));
        page.setInputFiles("#file", new FilePayload("surat.pdf", "application/pdf", modified));
        page.click("button[type=submit]");

        assertThat(page.locator("[data-status=invalid] .status-label")).hasText("Diubah");
    }

    @Test
    void verifyPagesAreNotOnSignHost() {
        var response = page.navigate(signUrl("/verify"));
        assertThat(response.status()).isEqualTo(404);
    }

    private Document signed() {
        var cmd = new Commands.Submit("siakad:surat:" + UUID.randomUUID(), letterType,
                "Surat Pengantar Magang di PT Sinar Teknologi Nusantara",
                new Commands.Subject("Aisyah Putri Rahmawati", "2021110001", "NIM"),
                LocalDate.of(2026, 11, 26), List.of(new Commands.SignerAssignment(kaprodi.getUsername(), BOX_RIGHT, null)),
                WorkflowType.SINGLE, "https://siakad.test.local/cb", "surat.pdf", Fixtures.pdf(1));
        Document doc = signingService.submit(cmd, null, "siakad", "10.0.0.1").document();
        return signingService.sign(doc.getId(), kaprodi.getUsername(), SigningService.READ_STATEMENT, "10.0.0.2");
    }
}
