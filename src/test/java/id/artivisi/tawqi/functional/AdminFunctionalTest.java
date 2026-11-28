package id.artivisi.tawqi.functional;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static id.artivisi.tawqi.support.Fixtures.BOX_RIGHT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.microsoft.playwright.Browser;
import id.artivisi.tawqi.domain.Document;
import id.artivisi.tawqi.domain.DocumentStatus;
import id.artivisi.tawqi.domain.MailMessage;
import id.artivisi.tawqi.domain.PortalAccount;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.domain.WorkflowType;
import id.artivisi.tawqi.repository.AuditEntryRepository;
import id.artivisi.tawqi.repository.MailMessageRepository;
import id.artivisi.tawqi.repository.PortalAccountRepository;
import id.artivisi.tawqi.repository.SignerCertificateRepository;
import id.artivisi.tawqi.repository.SignerRepository;
import id.artivisi.tawqi.service.AdminService;
import id.artivisi.tawqi.service.Commands;
import id.artivisi.tawqi.service.OpenBaoPkiService;
import id.artivisi.tawqi.service.SigningService;
import id.artivisi.tawqi.support.Fixtures;
import id.artivisi.tawqi.support.Http;
import id.artivisi.tawqi.support.Mailbox;
import id.artivisi.tawqi.ui.PlaywrightTestBase;
import java.io.ByteArrayInputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateFactory;
import java.security.cert.X509CRL;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * docs/manual/01-admin.md in a desktop browser: an admin logs in with Google (an OIDC
 * container stands in for Google) and registers officials, records identity checks, ends
 * positions, issues API keys, revokes documents, reads the audit log and retries delivery.
 * Screenshots taken here are the ones the manual shows.
 */
class AdminFunctionalTest extends PlaywrightTestBase {

    @Autowired
    private AdminService adminService;
    @Autowired
    private Fixtures fixtures;
    @Autowired
    private SigningService signingService;
    @Autowired
    private PortalAccountRepository accountRepository;
    @Autowired
    private SignerRepository signerRepository;
    @Autowired
    private SignerCertificateRepository certificateRepository;
    @Autowired
    private MailMessageRepository mailRepository;
    @Autowired
    private AuditEntryRepository auditRepository;
    @Autowired
    private OpenBaoPkiService openBaoPkiService;
    @Autowired
    private TransactionTemplate tx;

    private String id;
    private String adminEmail;
    private String letterType;

    @Override
    protected Browser.NewContextOptions contextOptions() {
        return new Browser.NewContextOptions().setViewportSize(1280, 900).setLocale("id-ID");
    }

    @BeforeEach
    void setUp() {
        id = UUID.randomUUID().toString().substring(0, 8);
        adminEmail = "admin." + id + "@test.local";
        letterType = fixtures.documentType("SURAT_PENGANTAR_MAGANG", "Surat Pengantar Magang");
        adminService.grantAdmin(adminEmail, "test", null);
    }

    /** Manual §1: register a position, record the identity check; the invitation goes out. */
    @Test
    void registerOfficialAndRecordIdentityCheck() {
        String email = "kaak." + id + "@test.local";
        loginAsAdmin();
        assertThat(page.locator("[data-tile=awaiting-identity]")).isVisible();
        manualScreenshot("admin/ringkasan");

        page.navigate(signUrl("/admin/pejabat/baru"));
        page.fill("#email", email);
        page.fill("#displayName", "Wahyudin, S.Kom., M.E.");
        page.fill("#position", "Kepala Bagian Administrasi Akademik dan Kemahasiswaan");
        page.fill("#username", "kaak-" + id);
        page.fill("#skNumber", "009/SK-SDM/STMIK-TZK/II/2024");
        page.fill("#skDate", "2024-02-19");
        page.fill("#termStart", "2024-02-19");
        page.fill("#termEnd", LocalDate.now().plusYears(1).toString());
        page.check("input[name=documentTypes][value=" + letterType + "]");
        manualScreenshot("admin/pejabat-baru");
        page.click("form[action$='/admin/pejabat'] button[type=submit]");

        assertThat(page.locator("[data-flash=done]")).containsText("didaftarkan");
        assertThat(page.locator("[data-position=kaak-" + id + "] [data-state]"))
                .hasAttribute("data-state", "AWAITING_ACTIVATION");
        assertThat(await().atMost(Duration.ofSeconds(20)).until(() -> Mailbox.to(email), m -> !m.isEmpty())
                .getFirst().subject()).startsWith("Aktivasi tanda tangan elektronik");

        page.fill("#checkedBy", "Admin Uji, Bagian SDM");
        page.fill("#documents", "KTP, SK 009/SK-SDM/STMIK-TZK/II/2024");
        manualScreenshot("admin/pemeriksaan-identitas");
        page.click("[data-section=identity] button[type=submit]");

        assertThat(page.locator("[data-flash=done]")).containsText("Pemeriksaan identitas dicatat");
        PortalAccount account = accountRepository.findByEmail(email).orElseThrow();
        assertThat(account.isIdentityChecked()).isTrue();
        assertThat(account.getIdentityCheckedBy()).isEqualTo("Admin Uji, Bagian SDM");
        assertThat(page.locator("tr[data-action=IDENTITY_CHECKED]")).containsText(adminEmail);
    }

    /** An admin acting on their own account is allowed and recorded as SELF_ACTION. */
    @Test
    void selfActionIsRecorded() {
        loginAsAdmin();
        PortalAccount self = accountRepository.findByEmail(adminEmail).orElseThrow();
        page.navigate(signUrl("/admin/pejabat/" + self.getId()));
        page.fill("#checkedBy", "Diri sendiri");
        page.fill("#documents", "KTP");
        page.click("[data-section=identity] button[type=submit]");

        assertThat(page.locator("[data-flash=done]")).isVisible();
        assertThat(page.locator("tr[data-action=SELF_ACTION]")).containsText("IDENTITY_CHECKED");
    }

    /** Manual §2: ending a position revokes its certificate, which then appears on the CRL. */
    @Test
    void endingPositionRevokesCertificate() {
        Signer signer = fixtures.activePersonalSigner("Dr. Lama, M.T.", "Ketua Program Studi", Set.of(letterType));
        String serial = certificateRepository.findBySignerAndActiveTrue(signer).orElseThrow().getCertificateSerial();
        loginAsAdmin();

        page.navigate(signUrl("/admin/penanda-tangan/" + signer.getId()));
        assertThat(page.locator("h1 [data-state]")).hasAttribute("data-state", "ACTIVE");
        page.fill("#reason", "Masa jabatan berakhir");
        manualScreenshot("admin/hentikan-jabatan");
        page.click("form[action$=akhiri] button[type=submit]");

        assertThat(page.locator("h1 [data-state]")).hasAttribute("data-state", "ENDED");
        assertThat(page.locator("[data-certificate=revoked]")).containsText("Masa jabatan berakhir");
        assertThat(certificateRepository.findBySignerAndActiveTrue(signer)).isEmpty();
        assertThat(signerRepository.findById(signer.getId()).orElseThrow().isEnded()).isTrue();
        assertThat(crlSerials()).contains(new BigInteger(serial.replace(":", "").replace("-", ""), 16));
    }

    /** Manual §3.2: the API key is shown once; a new key replaces the old one at once. */
    @Test
    void applicationKeyIsShownOnceAndReplaced() {
        String code = "UJI_" + id.toUpperCase().replaceAll("[^A-Z0-9]", "X");
        loginAsAdmin();
        page.navigate(signUrl("/admin/key-institusi/baru"));
        assertThat(page.locator("aside.guide")).containsText("Apa itu tanda tangan otomatis?");
        manualScreenshot("admin/tanda-tangan-otomatis-baru");
        page.navigate(signUrl("/admin/jenis-dokumen"));
        page.fill("#code", code);
        page.fill("#name", "Surat Uji " + id);
        page.click("form[action$=jenis-dokumen] button[type=submit]");
        assertThat(page.locator("[data-type=" + code + "]")).isVisible();

        page.navigate(signUrl("/admin/aplikasi/baru"));
        page.fill("#name", "app-" + id);
        page.fill("#portalReturnUrl", "https://app.test.local/");
        page.check("input[name=documentTypes][value=" + code + "]");
        page.click("form[action$='/admin/aplikasi'] button[type=submit]");
        String firstKey = page.locator("[data-secret=api-key]").textContent().trim();
        assertThat(page.locator("[data-secret=webhook-secret]")).not().isEmpty();
        manualScreenshot("admin/aplikasi-kredensial");
        assertThat(apiStatus(firstKey)).isEqualTo(404);

        page.click("text=Selesai, buka halaman aplikasi");
        page.click("form[action$=kredensial] button[type=submit]");
        String secondKey = page.locator("[data-secret=api-key]").textContent().trim();
        assertThat(secondKey).isNotEqualTo(firstKey);
        assertThat(apiStatus(firstKey)).isEqualTo(401);
        assertThat(apiStatus(secondKey)).isEqualTo(404);
    }

    /** Manual §4 and §5: revoke a signed document, find it in the audit log and its CSV export. */
    @Test
    void revokeDocumentAndExportAuditLog() {
        Signer signer = fixtures.activePersonalSigner("Dr. Penanda, M.T.", "Ketua Program Studi", Set.of(letterType));
        var cmd = new Commands.Submit("silincah:surat:" + UUID.randomUUID(), letterType, "Surat Pengantar " + id,
                new Commands.Subject("Aisyah Putri Rahmawati", "2021110001", "NIM"), LocalDate.of(2026, 11, 26),
                List.of(new Commands.SignerAssignment(signer.getUsername(), BOX_RIGHT)),
                WorkflowType.SINGLE, null, "surat.pdf", Fixtures.pdf(1));
        Document doc = signingService.submit(cmd, null, "silincah", "10.0.0.1").document();
        signingService.sign(doc.getId(), signer.getUsername(), "10.0.0.2");
        loginAsAdmin();

        page.navigate(signUrl("/admin/dokumen?q=" + doc.getDocumentCode()));
        page.click("[data-document='" + doc.getDocumentCode() + "'] a");
        page.fill("#reason", "Diterbitkan ulang dengan nama perusahaan yang benar");
        manualScreenshot("admin/cabut-dokumen");
        page.click("form[action$=cabut] button[type=submit]");

        assertThat(page.locator("h1 [data-status]")).hasAttribute("data-status", "REVOKED");
        assertThat(signingService.document(doc.getId()).getStatus()).isEqualTo(DocumentStatus.REVOKED);

        page.navigate(signUrl("/admin/audit?aktor=" + adminEmail));
        assertThat(page.locator("tr[data-action=REVOKED]")).containsText("Diterbitkan ulang");
        manualScreenshot("admin/audit");
        var csv = Http.client(port, SIGN_HOST).get().uri("/admin/audit.csv?aktor=" + adminEmail)
                .header("Cookie", sessionCookie()).retrieve().toEntity(byte[].class);
        assertThat(csv.getStatusCode().value()).isEqualTo(200);
        assertThat(csv.getHeaders().getContentType().toString()).startsWith("text/csv");
        assertThat(new String(csv.getBody(), StandardCharsets.UTF_8))
                .startsWith("created_at,actor,action,entity_type,entity_id,ip_address,details")
                .contains("\"REVOKED\"").contains("Diterbitkan ulang");
    }

    /** A failed email is sent again after the admin retries it. */
    @Test
    void failedMailIsRetried() {
        String recipient = "gagal." + id + "@test.local";
        MailMessage failed = new MailMessage(MailMessage.Kind.ACTIVATION_INVITE, recipient, "Uji kirim ulang " + id,
                "Isi uji.", null, Instant.now(), "test");
        failed.recordFailure("MailSendException: relay refused", Instant.now(), null);
        UUID mailId = mailRepository.save(failed).getId();
        loginAsAdmin();

        page.navigate(signUrl("/admin/pengiriman"));
        assertThat(page.locator("[data-mail='" + recipient + "']")).containsText("relay refused");
        manualScreenshot("admin/pengiriman");
        page.click("[data-mail='" + recipient + "'] button");

        assertThat(page.locator("[data-flash=done]")).isVisible();
        await().atMost(Duration.ofSeconds(20)).until(() ->
                mailRepository.findById(mailId).orElseThrow().getStatus() == MailMessage.Status.SENT);
        assertThat(Mailbox.to(recipient)).extracting(Mailbox.Mail::subject).contains("Uji kirim ulang " + id);
    }

    /** An official without the admin role gets 403; an admin without a position lands on the admin pages. */
    @Test
    void adminPagesNeedTheAdminRole() {
        Signer official = fixtures.activePersonalSigner("Dr. Biasa, M.T.", "Ketua Program Studi", Set.of(letterType));
        String officialEmail = tx.execute(s -> signerRepository.findById(official.getId()).orElseThrow()
                .getPortalAccount().getEmail());
        page.navigate(signUrl("/dokumen"));
        googleLogin("sub-" + officialEmail, officialEmail, true, "test.local");
        assertThat(page.navigate(signUrl("/admin")).status()).isEqualTo(403);
        assertThat(page.navigate(signUrl("/admin/pejabat")).status()).isEqualTo(403);

        context.clearCookies();
        loginAsAdmin();
        assertThat(page.navigate(signUrl("/")).url()).endsWith("/admin");
        assertThat(page.navigate(signUrl("/dokumen")).status()).isEqualTo(403);
    }

    /**
     * An official who is also an admin acts in one role at a time: as official by default,
     * as admin after switching; each role's pages are refused in the other. The switch is audited.
     */
    @Test
    void officialWhoIsAdminSwitchesRole() {
        Signer official = fixtures.activePersonalSigner("Endy Muhardin, S.T., M.E.", "Wakil Ketua I",
                Set.of(letterType));
        String email = tx.execute(s -> signerRepository.findById(official.getId()).orElseThrow()
                .getPortalAccount().getEmail());
        adminService.grantAdmin(email, "test", null);
        page.navigate(signUrl("/"));
        googleLogin("sub-" + email, email, true, "test.local");

        assertThat(page.locator(".role-switch")).hasAttribute("data-active-role", "SIGNER");
        assertThat(page.navigate(signUrl("/admin")).status()).isEqualTo(403);

        page.navigate(signUrl("/aktivasi"));
        manualScreenshot("admin/pilih-peran");
        page.click(".role-switch button[value=ADMIN]");
        assertThat(page.locator("h1")).hasText("Ringkasan");
        assertThat(page.locator(".role-switch")).hasAttribute("data-active-role", "ADMIN");
        assertThat(page.navigate(signUrl("/dokumen")).status()).isEqualTo(403);

        page.navigate(signUrl("/admin"));
        page.click(".role-switch button[value=SIGNER]");
        assertThat(page.locator(".role-switch")).hasAttribute("data-active-role", "SIGNER");
        assertThat(page.navigate(signUrl("/dokumen")).status()).isEqualTo(200);

        UUID accountId = accountRepository.findByEmail(email).orElseThrow().getId();
        assertThat(auditRepository.findByEntityTypeAndEntityIdOrderByCreatedAtDesc("PortalAccount", accountId))
                .extracting(e -> e.getAction()).containsSubsequence("ROLE_SWITCHED", "ROLE_SWITCHED");
    }

    /** A person cannot switch to a role they do not hold. */
    @Test
    void cannotSwitchToRoleNotHeld() {
        loginAsAdmin();
        assertThat(page.locator(".role-switch")).hasCount(0);
        String token = page.locator("form[action$=keluar] input[name=_csrf]").getAttribute("value");
        var response = Http.client(port, SIGN_HOST).post().uri("/peran")
                .header("Cookie", sessionCookie())
                .contentType(org.springframework.http.MediaType.APPLICATION_FORM_URLENCODED)
                .body("peran=SIGNER&_csrf=" + token).retrieve().toBodilessEntity();
        assertThat(response.getStatusCode().value()).isEqualTo(403);
    }

    /** Admins are listed and granted on their own page under Sistem & integrasi, apart from the officials. */
    @Test
    void adminPageGrantsAndRevokes() {
        String other = "staf.sdm." + id + "@test.local";
        loginAsAdmin();
        page.navigate(signUrl("/admin/admin"));
        assertThat(page.locator(".admin-nav")).hasAttribute("data-nav-group", "SISTEM");
        page.fill("#admin-email", other);
        page.click("form[action$='/admin/admin'] button[type=submit]");

        assertThat(page.locator("[data-admin='" + other + "']")).isVisible();
        manualScreenshot("admin/admin");
        page.navigate(signUrl("/admin/pejabat"));
        assertThat(page.locator("[data-account='" + other + "']")).hasCount(0);

        page.navigate(signUrl("/admin/admin"));
        page.click("[data-admin='" + other + "'] button");
        assertThat(page.locator("[data-flash=done]")).containsText("Peran admin dicabut");
        assertThat(page.locator("[data-admin='" + other + "']")).hasCount(0);
        assertThat(accountRepository.findByEmail(other).orElseThrow().isAdmin()).isFalse();

        page.navigate(signUrl("/admin/sistem"));
        assertThat(page.locator("[data-section=clients]")).isVisible();
        manualScreenshot("admin/status-sistem");
    }

    /** The admin role is checked on every request: removing it takes effect in an open session. */
    @Test
    void removedAdminLosesAccessAtOnce() {
        String other = "admin2." + id + "@test.local";
        adminService.grantAdmin(other, "test", null);
        loginAsAdmin();
        PortalAccount self = accountRepository.findByEmail(adminEmail).orElseThrow();
        adminService.revokeAdmin(self.getId(), other, null);

        assertThat(page.navigate(signUrl("/admin")).status()).isEqualTo(403);
        assertThat(auditRepository.findByEntityTypeAndEntityIdOrderByCreatedAtDesc("PortalAccount", self.getId()))
                .extracting(e -> e.getAction()).contains("ADMIN_REVOKED");
    }

    // ---------------------------------------------------------------- helpers

    private void loginAsAdmin() {
        page.navigate(signUrl("/admin"));
        googleLogin("sub-" + adminEmail, adminEmail, true, "test.local");
        assertThat(page.locator("h1")).hasText("Ringkasan");
    }

    /** The browser's session cookie, for requests made outside the browser. */
    private String sessionCookie() {
        return context.cookies().stream().filter(c -> c.name.equals("JSESSIONID"))
                .map(c -> c.name + "=" + c.value).findFirst().orElseThrow();
    }

    private int apiStatus(String apiKey) {
        return Http.client(port, SIGN_HOST).get().uri("/api/v1/documents/" + UUID.randomUUID())
                .header("X-API-Key", apiKey).retrieve().toBodilessEntity().getStatusCode().value();
    }

    private List<BigInteger> crlSerials() {
        try {
            X509CRL crl = (X509CRL) CertificateFactory.getInstance("X.509").generateCRL(new ByteArrayInputStream(
                    openBaoPkiService.getCrlPem().getBytes(StandardCharsets.US_ASCII)));
            return crl.getRevokedCertificates().stream().map(c -> c.getSerialNumber()).toList();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
