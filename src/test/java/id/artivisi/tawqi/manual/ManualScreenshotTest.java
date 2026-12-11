package id.artivisi.tawqi.manual;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.options.FilePayload;
import id.artivisi.tawqi.TawqiTestConfig;
import id.artivisi.tawqi.domain.Document;
import id.artivisi.tawqi.domain.WebhookDelivery;
import id.artivisi.tawqi.repository.DocumentRepository;
import id.artivisi.tawqi.repository.PortalAccountRepository;
import id.artivisi.tawqi.repository.SignerRepository;
import id.artivisi.tawqi.repository.WebhookDeliveryRepository;
import id.artivisi.tawqi.service.PortalDocumentService;
import id.artivisi.tawqi.service.SigningService;
import id.artivisi.tawqi.service.Totp;
import id.artivisi.tawqi.support.Fixtures;
import id.artivisi.tawqi.ui.PlaywrightTestBase;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Takes every screenshot of the user manual (docs/manual) on an installation of its own: a
 * fresh database loaded with the STMIK demo seed pack (src/test/resources/demo/stmik), the STMIK
 * hosts and colours, and an OpenBao institution named STMIK Tazkia. The functional tests take no
 * screenshots, so nothing they create shows up in the manual.
 *
 * <p>The methods run in order and build on each other's actions, so the audit log at the end
 * shows what an installation in use looks like.
 *
 * <pre>./mvnw test -Dtest=ManualScreenshotTest</pre>
 */
// test last: its values (hosts, OpenBao mounts, logo) win over the sandbox profile's.
@ActiveProfiles(profiles = {"sandbox", "test"}, inheritProfiles = false)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ManualScreenshotTest extends PlaywrightTestBase {

    private static final String CODE = "stmik";
    private static final String DOMAIN = "demo.invalid";
    private static final String ADMIN = "tik@" + DOMAIN;
    /** Official and admin: Kepala Bagian Administrasi Akademik dan Kemahasiswaan. */
    private static final String AHMAD = "ahmad.fauzan@" + DOMAIN;
    /** Wakil Ketua I, with a second position (Kaprodi TI) waiting for activation. */
    private static final String RINA = "rina.hartati@" + DOMAIN;
    /** Kaprodi SI since November 2026. */
    private static final String BUDI = "budi.santoso@" + DOMAIN;

    /** TOTP secrets enrolled during the run, by email. */
    private static final Map<String, String> SECRETS = new HashMap<>();

    @Autowired
    private DocumentRepository documentRepository;
    @Autowired
    private SignerRepository signerRepository;
    @Autowired
    private PortalAccountRepository accountRepository;
    @Autowired
    private WebhookDeliveryRepository webhookRepository;
    @Autowired
    private SigningService signingService;
    @Autowired
    private PortalDocumentService documentService;

    @DynamicPropertySource
    static void installation(DynamicPropertyRegistry r) {
        String[] approle = stmikInstitution();
        r.add("spring.cloud.vault.app-role.role-id", () -> approle[0]);
        r.add("spring.cloud.vault.app-role.secret-id", () -> approle[1]);
        r.add("tawqi.openbao.pki-mount", () -> "pki-" + CODE);
        r.add("tawqi.openbao.transit-mount", () -> "transit-" + CODE);
        r.add("tawqi.institution.name", () -> "STMIK Tazkia");
        r.add("tawqi.institution.code", () -> CODE);
        r.add("tawqi.hosts.sign", () -> MANUAL_SIGN_HOST);
        r.add("tawqi.hosts.verify", () -> MANUAL_VERIFY_HOST);
        r.add("tawqi.hosts.verify-base-url", () -> "https://" + MANUAL_VERIFY_HOST + "/d/");
        r.add("tawqi.hosts.sign-base-url", () -> "https://" + MANUAL_SIGN_HOST + "/");
        r.add("tawqi.signing.document-code-prefix", () -> "STMIK");
        r.add("tawqi.portal.allowed-email-domains", () -> DOMAIN);
        r.add("tawqi.portal.totp-issuer", () -> "Tanda Tangan STMIK Tazkia");
        r.add("tawqi.mail.from", () -> "Tawqi STMIK Tazkia <tawqi@" + DOMAIN + ">");
        r.add("tawqi.mail.security-notice-recipients", () -> "it@" + DOMAIN + ",sdm@" + DOMAIN);
        r.add("tawqi.branding.primary-color", () -> "#194189");
        r.add("tawqi.branding.accent-color", () -> "#ee7b1d");
        r.add("tawqi.sandbox.pack", () -> "src/test/resources/demo/" + CODE + "/seed.yml");
        r.add("management.server.port", () -> "0");
        r.add("tawqi.sandbox.set-up-open-bao", () -> "false");
    }

    /** OpenBao institution "STMIK Tazkia" on the shared container, created once: {role-id, secret-id}. */
    private static synchronized String[] stmikInstitution() {
        if (TawqiTestConfig.bao("sh", "-c", "bao secrets list -format=json").contains("\"pki-" + CODE + "/\"")) {
            throw new IllegalStateException("OpenBao institution " + CODE + " exists: run ManualScreenshotTest once per JVM");
        }
        TawqiTestConfig.bao("sh", "/openbao/scripts/institution.sh", "csr", CODE, "STMIK Tazkia", "/tmp/stmik.csr");
        TawqiTestConfig.bao("sh", "/openbao/scripts/root-ca.sh", "sign", "/tmp/stmik.csr", "/tmp/stmik.pem");
        TawqiTestConfig.bao("sh", "/openbao/scripts/institution.sh", "import", CODE, "STMIK Tazkia", "/tmp/stmik.pem",
                MANUAL_VERIFY_HOST);
        String roleId = TawqiTestConfig.bao("bao", "read", "-field=role_id", "auth/approle/role/tawqi-" + CODE + "/role-id");
        String secretId = TawqiTestConfig.bao("bao", "write", "-f", "-field=secret_id",
                "auth/approle/role/tawqi-" + CODE + "/secret-id");
        return new String[] {roleId, secretId};
    }

    @Override
    protected String signHost() {
        return MANUAL_SIGN_HOST;
    }

    @Override
    protected String verifyHost() {
        return MANUAL_VERIFY_HOST;
    }

    /** Admin pages are read on a computer. */
    @Override
    protected Browser.NewContextOptions contextOptions() {
        return new Browser.NewContextOptions().setViewportSize(1280, 800).setDeviceScaleFactor(2).setLocale("id-ID");
    }

    /** Portal and verification pages are opened from an email link or a QR scan on a phone. */
    private void phone() {
        context.close();
        context = browser.newContext(super.contextOptions());
        page = context.newPage();
        page.setDefaultTimeout(15_000);
    }

    // ------------------------------------------------------------------ verification (03-verifikasi)

    @Test
    @Order(1)
    void verification() {
        phone();
        page.navigate(verifyUrl("/d/" + document("siakad:surat:demo-0001").getVerificationToken()));
        assertThat(page.locator("[data-status=valid]")).isVisible();
        manualScreenshot("verifikasi/dokumen-sah");

        page.navigate(verifyUrl("/d/" + document("siakad:surat:demo-0004").getVerificationToken()));
        assertThat(page.locator("[data-status=revoked]")).isVisible();
        manualScreenshot("verifikasi/dokumen-dicabut");

        page.navigate(verifyUrl("/d/" + "x".repeat(22)));
        manualScreenshot("verifikasi/tidak-ditemukan");

        page.navigate(verifyUrl("/verify"));
        manualScreenshot("verifikasi/unggah-pdf");

        byte[] pdf = signingService.signedPdf(document("pmb:pendaftar:demo-0008"));
        byte[] modified = java.util.Arrays.copyOf(pdf, pdf.length + 3);
        modified[pdf.length] = '%';
        modified[pdf.length + 1] = 'x';
        modified[pdf.length + 2] = '\n';
        page.setInputFiles("#file", new FilePayload("surat-penerimaan.pdf", "application/pdf", modified));
        page.click("button[type=submit]");
        assertThat(page.locator("[data-status=invalid]")).isVisible();
        manualScreenshot("verifikasi/unggah-diubah");
    }

    // ------------------------------------------------------------------ officials (02-penanda-tangan)

    @Test
    @Order(2)
    void loginAndRefusal() {
        phone();
        page.navigate(signUrl("/"));
        page.waitForURL("**/masuk**");
        manualScreenshot("penanda-tangan/masuk");

        oidcLogin("sub-dosen", "dosen.tamu@" + DOMAIN, true, DOMAIN);
        assertThat(page.locator("[data-refusal=NOT_REGISTERED]")).isVisible();
        manualScreenshot("penanda-tangan/belum-terdaftar");
    }

    /** Rina's second position waits for activation; her first one is active but she has no authenticator yet. */
    @Test
    @Order(3)
    void activation() {
        phone();
        page.navigate(signUrl("/"));
        oidcLogin("sub-rina", RINA, true, DOMAIN);
        page.waitForURL("**/aktivasi**");
        assertThat(page.locator("[data-position=pending]")).containsText("Teknik Informatika");
        manualScreenshot("penanda-tangan/aktivasi");

        enrol(RINA, true);
        assertThat(page.locator("[data-status=activated]")).isVisible();
        manualScreenshot("penanda-tangan/aktivasi-selesai");
    }

    @Test
    @Order(4)
    void signAndReject() {
        phone();
        page.navigate(signUrl("/"));
        oidcLogin("sub-budi", BUDI, true, DOMAIN);
        page.waitForURL("**/aktivasi**");
        enrol(BUDI, false);

        page.navigate(signUrl("/dokumen"));
        assertThat(page.locator("[data-stage=YOUR_TURN]").first()).isVisible();
        manualScreenshot("penanda-tangan/daftar-dokumen");

        Document letter = document("siakad:surat:demo-0013");
        page.navigate(signUrl("/dokumen/" + letter.getId()));
        page.waitForFunction("() => [...document.querySelectorAll('.page img')].every(i => i.complete)");
        manualScreenshot("penanda-tangan/dokumen");
        manualScreenshot("penanda-tangan/isi-dokumen", page.locator("section.card:has(.page)"));
        manualScreenshot("penanda-tangan/pdf-sebelum", documentService.currentPdf(account(BUDI), letter.getId()), 1);

        Locator sign = page.locator("form[action$=tandatangan]");
        page.check("input[name=setuju]");
        sign.locator("#kode").fill(nextCode(BUDI));
        manualScreenshot("penanda-tangan/tanda-tangani", sign);
        sign.locator("button[type=submit]").click();
        assertThat(page.locator("[data-status=signed]")).isVisible();
        manualScreenshot("penanda-tangan/ditandatangani");
        byte[] signed = documentService.currentPdf(account(BUDI), letter.getId());
        manualScreenshot("penanda-tangan/pdf-sesudah", signed, 1);
        manualScreenshot("verifikasi/dokumen-bertanda-tangan", signed, 1);

        page.navigate(signUrl("/dokumen/" + document("siakad:surat:demo-0002").getId()));
        Locator reject = page.locator("form[action$=tolak]");
        reject.locator("#alasan").fill("Lama magang di surat dua bulan, di surat permohonan mahasiswa tiga bulan.");
        manualScreenshot("penanda-tangan/tolak", reject);
        reject.locator("button[type=submit]").click();
        assertThat(page.locator("[data-status=rejected]")).isVisible();
    }

    // ------------------------------------------------------------------ admin (01-admin)

    /** Ahmad is an official and an admin: he starts as official and switches. */
    @Test
    @Order(5)
    void roleSwitch() {
        page.navigate(signUrl("/"));
        oidcLogin("sub-ahmad", AHMAD, true, DOMAIN);
        page.waitForURL("**/aktivasi**");
        enrol(AHMAD, false);
        page.navigate(signUrl("/dokumen"));
        assertThat(page.locator(".role-switch")).isVisible();
        manualScreenshot("admin/pilih-peran");

        page.click(".role-switch button[value=ADMIN]");
        assertThat(page.locator("h1")).hasText("Ringkasan");
    }

    @Test
    @Order(6)
    void overviewAndPositions() {
        await().atMost(Duration.ofSeconds(30)).until(() ->
                !webhookRepository.findByStatusOrderByCreatedAtAsc(WebhookDelivery.Status.FAILED).isEmpty());
        loginAsAdmin();
        manualScreenshot("admin/ringkasan");

        page.navigate(signUrl("/admin/jabatan"));
        manualScreenshot("admin/jabatan");

        page.navigate(signUrl("/admin/jabatan/baru"));
        page.fill("#title", "Ketua Program Studi Bisnis Digital");
        page.fill("#code", "kaprodi.bd");
        page.locator("input[name=documentTypes][value=SURAT_PENGANTAR_MAGANG]").check();
        page.locator("input[name=documentTypes][value=MEMO]").check();
        page.locator("input[name=apiClients][value=siakad]").check();
        manualScreenshot("admin/jabatan-baru", page.locator("form[action$='/admin/jabatan']"));
        page.click("form[action$='/admin/jabatan'] button[type=submit]");

        Locator appoint = page.locator("[data-section=appoint]");
        appoint.locator("input[name=skFile]").setInputFiles(
                new FilePayload("SK-049-2026.pdf", "application/pdf", Fixtures.pdf(1)));
        appoint.locator("input[name=email]").fill("dewi.anggraini@" + DOMAIN);
        appoint.locator("input[name=displayName]").fill("Dewi Anggraini, S.E., M.M.");
        appoint.locator("input[name=nip]").fill("2015030027");
        appoint.locator("input[name=nidn]").fill("0402039101");
        appoint.locator("input[name=skNumber]").fill("049/SK/KET/XII/2026");
        appoint.locator("input[name=skDate]").fill("2026-12-04");
        appoint.locator("input[name=termStart]").fill("2026-12-07");
        appoint.locator("input[name=termEnd]").fill("2030-12-06");
        appoint.locator("input[name=emailNamedInSk]").check();
        manualScreenshot("admin/tetapkan-pemegang", appoint);
        appoint.locator("button[type=submit]").click();
        assertThat(page.locator("[data-section=holders]")).containsText("Dewi Anggraini");
    }

    @Test
    @Order(7)
    void positionDetail() {
        loginAsAdmin();
        page.navigate(signUrl("/admin/penanda-tangan/" + signer("kaprodi.si")));
        Locator holders = page.locator("[data-section=holders]");
        assertThat(holders).containsText("Ahmad Fauzan");
        manualScreenshot("admin/jabatan-detail", holders);

        Locator types = page.locator("form[action$='/jenis-dokumen']");
        manualScreenshot("admin/jenis-dokumen-jabatan", types);

        Locator budi = page.locator("tr[data-holder='" + BUDI + "'] + tr");
        budi.locator("summary", new Locator.LocatorOptions().setHasText("Akhiri")).click();
        budi.locator("textarea[name=reason]").first().fill("SK pemberhentian 052/SK/KET/XII/2026");
        manualScreenshot("admin/akhiri-pemegang", budi);
        budi.locator("summary", new Locator.LocatorOptions().setHasText("Akhiri")).click();

        budi.locator("summary", new Locator.LocatorOptions().setHasText("Ubah nama")).click();
        budi.locator("input[name=displayName]").fill("Dr. Budi Santoso, S.Kom., M.Kom.");
        budi.locator("details:has(summary:has-text('Ubah nama')) textarea[name=reason]")
                .fill("Gelar doktor, ijazah 1123/UI/2026");
        manualScreenshot("admin/ubah-nama-pemegang", budi);

        Locator rename = page.locator("[data-section=rename-position]");
        rename.locator("input[name=title]").fill("Ketua Program Studi Sistem dan Teknologi Informasi");
        rename.locator("textarea[name=reason]").fill("Perubahan nomenklatur, SK 053/SK/KET/XII/2026");
        manualScreenshot("admin/ubah-nama-jabatan", rename);
    }

    @Test
    @Order(8)
    void officials() {
        loginAsAdmin();
        page.navigate(signUrl("/admin/pejabat"));
        manualScreenshot("admin/pejabat");

        page.navigate(signUrl("/admin/pejabat/" + account(RINA)));
        assertThat(page.locator("form[action$=reset-authenticator]")).isVisible();
        manualScreenshot("admin/pejabat-detail");
        manualScreenshot("admin/hapus-authenticator", page.locator("form[action$=reset-authenticator]"));
    }

    @Test
    @Order(9)
    void automaticSigningAndApplications() {
        loginAsAdmin();
        page.navigate(signUrl("/admin/key-institusi"));
        manualScreenshot("admin/tanda-tangan-otomatis");

        page.navigate(signUrl("/admin/key-institusi/baru"));
        Locator form = page.locator("form[action$='/admin/key-institusi']");
        form.locator("input[name=displayName]").fill("Layanan Keuangan Mandiri");
        form.locator("input[name=username]").fill("layanan-keuangan-mandiri");
        form.locator("input[name=unitName]").fill("Bagian Keuangan");
        form.locator("input[name=skNumber]").fill("054/SK/KET/XII/2026");
        form.locator("input[name=skDate]").fill("2026-12-05");
        form.locator("input[name=accountablePosition]").fill("Kepala Bagian Keuangan");
        manualScreenshot("admin/tanda-tangan-otomatis-baru", form);

        page.navigate(signUrl("/admin/jenis-dokumen"));
        manualScreenshot("admin/jenis-dokumen");

        page.navigate(signUrl("/admin/aplikasi"));
        manualScreenshot("admin/aplikasi");

        page.navigate(signUrl("/admin/aplikasi/baru"));
        page.fill("#name", "aplikasi-sdm");
        page.locator("input[name=documentTypes][value=MEMO]").check();
        page.click("form[action$='/admin/aplikasi'] button[type=submit]");
        assertThat(page.locator("[data-secret]").first()).isVisible();
        manualScreenshot("admin/aplikasi-kredensial");

        page.navigate(signUrl("/admin/aplikasi"));
        page.click("text=siakad");
        manualScreenshot("admin/aplikasi-detail");
    }

    @Test
    @Order(10)
    void documentsAndDelivery() {
        loginAsAdmin();
        page.navigate(signUrl("/admin/dokumen"));
        manualScreenshot("admin/dokumen");

        page.navigate(signUrl("/admin/dokumen/" + document("siakad:pengumuman:demo-0007").getId()));
        Locator revoke = page.locator("form[action$=cabut]");
        revoke.locator("textarea").fill("Jadwal ujian diubah; diganti pengumuman 013/PENG/XII/2026.");
        manualScreenshot("admin/cabut-dokumen", revoke);
        manualScreenshot("admin/dokumen-detail");

        page.navigate(signUrl("/admin/pengiriman"));
        assertThat(page.locator("body")).containsText("pmb.demo.invalid");
        manualScreenshot("admin/pengiriman");

        page.navigate(signUrl("/admin/sistem"));
        manualScreenshot("admin/status-sistem");

        page.navigate(signUrl("/admin/admin"));
        manualScreenshot("admin/admin");

        page.navigate(signUrl("/admin/audit"));
        manualScreenshot("admin/audit");
    }

    // ------------------------------------------------------------------ helpers

    private void loginAsAdmin() {
        page.navigate(signUrl("/admin"));
        oidcLogin("sub-tik", ADMIN, true, DOMAIN);
        assertThat(page.locator("h1")).hasText("Ringkasan");
    }

    /** Enrols the authenticator on the activation page; {@code consent} when a holding is pending. */
    private void enrol(String email, boolean consent) {
        String secret = page.locator("[data-totp-secret]").textContent().replace(" ", "");
        SECRETS.put(email, secret);
        page.fill("#kode", Totp.code(secret, Totp.step(Instant.now())));
        if (consent) {
            page.check("input[name=setuju]");
        }
        page.click("form.card button[type=submit]");
        assertThat(page.locator("[data-status=activated]")).isVisible();
    }

    /** A code for the step after the last one accepted: each code is accepted once. */
    private String nextCode(String email) {
        long used = accountRepository.findByEmail(email).orElseThrow().getTotpLastStep();
        return Totp.code(SECRETS.get(email), used + 1);
    }

    private Document document(String externalReference) {
        return documentRepository.findAll().stream()
                .filter(d -> d.getExternalReference().equals(externalReference)).findFirst().orElseThrow();
    }

    private UUID signer(String code) {
        return signerRepository.findByUsernameAndDeletedAtIsNull(code).orElseThrow().getId();
    }

    private UUID account(String email) {
        return accountRepository.findByEmail(email).orElseThrow().getId();
    }
}
