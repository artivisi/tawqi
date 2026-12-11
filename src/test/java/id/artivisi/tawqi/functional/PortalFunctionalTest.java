package id.artivisi.tawqi.functional;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static id.artivisi.tawqi.support.Fixtures.BOX_LEFT;
import static id.artivisi.tawqi.support.Fixtures.BOX_RIGHT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import id.artivisi.tawqi.config.BuildVersion;
import id.artivisi.tawqi.domain.Document;
import id.artivisi.tawqi.domain.DocumentStatus;
import id.artivisi.tawqi.domain.WorkflowType;
import id.artivisi.tawqi.repository.ApiClientRepository;
import id.artivisi.tawqi.repository.AuditEntryRepository;
import id.artivisi.tawqi.repository.PortalAccountRepository;
import id.artivisi.tawqi.service.ApiClientService;
import id.artivisi.tawqi.service.Commands;
import id.artivisi.tawqi.service.PortalAccountService;
import id.artivisi.tawqi.service.PositionService;
import id.artivisi.tawqi.service.SigningService;
import id.artivisi.tawqi.service.Totp;
import id.artivisi.tawqi.support.Fixtures;
import id.artivisi.tawqi.support.Mailbox;
import id.artivisi.tawqi.ui.PlaywrightTestBase;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.Optional;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * docs/manual/02-penanda-tangan.md in a phone-sized browser: Google login (an OIDC container
 * stands in for Google), activation with TOTP and consent, the email notice, signing and
 * rejecting. Screenshots taken here are the ones the manual shows.
 */
class PortalFunctionalTest extends PlaywrightTestBase {

    private static final Pattern DOCUMENT_LINK = Pattern.compile("http://sign\\.test\\.local/(dokumen/[0-9a-f-]{36})");

    @Autowired
    private Fixtures fixtures;
    @Autowired
    private BuildVersion build;
    @Autowired
    private PortalAccountService accountService;
    @Autowired
    private PositionService positionService;
    @Autowired
    private PortalAccountRepository accountRepository;
    @Autowired
    private SigningService signingService;
    @Autowired
    private ApiClientService apiClientService;
    @Autowired
    private ApiClientRepository apiClientRepository;
    @Autowired
    private TransactionTemplate tx;
    @Autowired
    private AuditEntryRepository auditRepository;

    private String letterType;
    private String email;
    private String username;
    private String clientName;

    @BeforeEach
    void setUp() {
        letterType = fixtures.documentType("SURAT_PENGANTAR_MAGANG", "Surat Pengantar Magang");
        String id = UUID.randomUUID().toString().substring(0, 8);
        email = "waket1." + id + "@test.local";
        username = "waket1-" + id;
        clientName = "siakad-" + id;
        apiClientService.create(clientName, Set.of(letterType), Set.of(), "test");
        tx.executeWithoutResult(s -> apiClientRepository.findByName(clientName).orElseThrow()
                .setPortalReturnUrl("https://siakad.test.local/", "test"));
    }

    /** Manual §1 and §2: activate from the client application's button, then sign from the email link. */
    @Test
    void activateThenSignFromEmailLink() {
        register(LocalDate.of(2024, 2, 19));
        assertThat(await().atMost(Duration.ofSeconds(20)).until(() -> Mailbox.to(email), m -> !m.isEmpty()).getFirst()
                .text()).contains("/aktivasi");

        page.navigate(signUrl("/aktivasi?client=" + clientName));
        page.waitForURL("**/masuk");
        login("sub-" + username, email, true, "test.local");

        page.waitForURL("**/aktivasi**");
        assertThat(page.locator("[data-position=pending]")).containsText("Wakil Ketua I");
        assertThat(page.locator("[data-position=pending]")).containsText("SK 003/SK-SDM/STMIK-TZK/II/2024");
        String secret = page.locator("[data-tawqi=totp-secret]").textContent().replace(" ", "");
        // The authenticator entry is titled by tawqi.portal.totp-issuer, not the product name.
        String qr = page.locator(".qr img").getAttribute("src");
        String enrollment = Fixtures.readQrCodePng(Base64.getDecoder().decode(qr.substring(qr.indexOf(',') + 1)));
        assertThat(enrollment).startsWith("otpauth://totp/Tanda%20Tangan%20Uji:")
                .contains("secret=" + secret).contains("&issuer=Tanda%20Tangan%20Uji&");
        page.fill("[data-tawqi=activate-code]", Totp.code(secret, Totp.step(Instant.now())));
        page.check("[data-tawqi=activate-consent]");
        page.click("[data-tawqi=activate-submit]");

        assertThat(page.locator("[data-status=activated]")).isVisible();
        assertThat(page.locator("[data-position=active]")).containsText("Wakil Ketua I");
        assertThat(page.locator("a.button")).hasAttribute("href", "https://siakad.test.local/");
        for (String to : List.of(email, "it@test.local", "sdm@test.local")) {
            Mailbox.Mail notice = activationNotice(to);
            assertThat(notice.text()).contains("Aplikasi authenticator didaftarkan");
            assertThat(notice.text()).contains("Jabatan diaktifkan: Wakil Ketua I (SK 003/SK-SDM/STMIK-TZK/II/2024)");
        }

        Document doc = submit("Surat Pengantar Magang di PT Sinar Teknologi Nusantara", username);
        String link = await().atMost(Duration.ofSeconds(20))
                .until(() -> Mailbox.to(email).stream().filter(m -> m.subject().startsWith("Menunggu tanda tangan"))
                        .toList(), m -> !m.isEmpty())
                .getFirst().text();
        Matcher m = DOCUMENT_LINK.matcher(link);
        assertThat(m.find()).isTrue();
        assertThat(m.group(1)).isEqualTo("dokumen/" + doc.getId());

        page.navigate(signUrl("/dokumen"));
        assertThat(page.locator("[data-stage=YOUR_TURN]")).containsText("Surat Pengantar Magang di PT Sinar");

        page.navigate(signUrl("/" + m.group(1)));
        assertThat(page.locator(".fields")).containsText(doc.getDocumentCode());
        assertThat(page.locator(".fields")).containsText("Aisyah Putri Rahmawati");
        assertThat(page.locator(".page img")).hasCount(1);
        page.waitForFunction("() => document.querySelector('.page img').complete");
        assertThat((Integer) page.locator(".page img").evaluate("img => img.naturalWidth")).isGreaterThan(500);

        // The activation code used the current step; the next one is the step after it.
        long used = accountRepository.findByEmail(email).orElseThrow().getTotpLastStep();
        String code = Totp.code(secret, used + 1);
        String statement = page.locator("form[action$=tandatangan] [data-statement]").textContent();
        page.check("input[name=setuju]");
        page.fill("form[action$=tandatangan] #kode", code);
        page.click("form[action$=tandatangan] button[type=submit]");

        assertThat(page.locator("[data-status=signed]")).isVisible();
        assertThat(signingService.document(doc.getId()).getStatus()).isEqualTo(DocumentStatus.SIGNED);
        // The audit entry carries the statement exactly as the page showed it, beside the hash of the PDF shown.
        var signedEntry = auditRepository.findByEntityTypeAndEntityIdOrderByCreatedAtDesc("Document", doc.getId())
                .stream().filter(e -> e.getAction().equals("SIGNED")).findFirst().orElseThrow();
        assertThat(signedEntry.getDetails()).containsEntry("statement", statement);
        assertThat(statement).isEqualTo(SigningService.READ_STATEMENT);
        assertThat(signedEntry.getDetails()).containsKey("inputSha256");
        String signedNotice = await().atMost(Duration.ofSeconds(20))
                .until(() -> Mailbox.to(email).stream()
                        .filter(mail -> mail.subject().equals("Sudah ditandatangani: " + doc.getTitle())).toList(),
                        l -> !l.isEmpty())
                .getFirst().text();
        assertThat(signedNotice).contains(doc.getDocumentCode()).contains("dokumen/" + doc.getId());
    }

    /** After an admin TOTP reset, the new enrollment is reported to the official, IT and SDM. */
    @Test
    void reEnrollmentAfterResetIsReported() {
        registerAndActivate();
        for (String to : List.of(email, "it@test.local", "sdm@test.local")) {
            activationNotice(to);
        }
        accountService.resetTotp(email, "admin@test.local");

        page.navigate(signUrl("/aktivasi"));
        page.waitForURL("**/aktivasi**");
        String secret = page.locator("[data-totp-secret]").textContent().replace(" ", "");
        page.fill("#kode", Totp.code(secret, Totp.step(Instant.now())));
        page.click("form.card button[type=submit]");
        assertThat(page.locator("[data-status=activated]")).isVisible();

        for (String to : List.of(email, "it@test.local", "sdm@test.local")) {
            List<Mailbox.Mail> notices = await().atMost(Duration.ofSeconds(20))
                    .until(() -> activationNotices(to), l -> l.size() == 2);
            assertThat(notices.getLast().text()).contains("Aplikasi authenticator didaftarkan")
                    .doesNotContain("Jabatan diaktifkan");
        }
    }

    /** A code is accepted once; a wrong code does not sign. */
    @Test
    void replayedCodeIsRefused() {
        String secret = registerAndActivate();
        Document doc = submit("Surat Pengantar Penelitian", username);
        long used = accountRepository.findByEmail(email).orElseThrow().getTotpLastStep();

        page.navigate(signUrl("/dokumen/" + doc.getId()));
        page.check("input[name=setuju]");
        page.fill("form[action$=tandatangan] #kode", Totp.code(secret, used));
        page.click("form[action$=tandatangan] button[type=submit]");

        assertThat(page.locator("[data-error=TOTP_WRONG]")).isVisible();
        assertThat(signingService.document(doc.getId()).getStatus()).isEqualTo(DocumentStatus.PENDING);
    }

    /** Manual §3: reject with a reason. */
    @Test
    void rejectWithReason() {
        registerAndActivate();
        Document doc = submit("Surat Pengantar Magang dengan nama perusahaan salah", username);

        page.navigate(signUrl("/dokumen/" + doc.getId()));
        assertThat(page.locator("[data-build-version]")).containsText(build.label());
        page.fill("#alasan", "Nama perusahaan salah tulis");
        page.click("form[action$=tolak] button[type=submit]");

        assertThat(page.locator("[data-status=rejected]")).isVisible();
        assertThat(signingService.document(doc.getId()).getStatus()).isEqualTo(DocumentStatus.REJECTED);
    }

    /** Sequential: the second signer sees the document as waiting for the first. */
    @Test
    void sequentialDocumentWaitsForEarlierSigner() {
        registerAndActivate();
        var first = fixtures.activePersonalSigner("Dr. Ahmad Fauzi, M.Kom.", "Ketua Program Studi Sistem Informasi",
                Set.of(letterType));
        tx.executeWithoutResult(s -> apiClientRepository.findByName(clientName).orElseThrow().getSigners().add(first));
        var cmd = new Commands.Submit("siakad:surat:" + UUID.randomUUID(), letterType, "Surat Tugas Bersama",
                new Commands.Subject("Aisyah Putri Rahmawati", "2021110001", "NIM"), LocalDate.of(2026, 11, 26),
                List.of(new Commands.SignerAssignment(first.getUsername(), BOX_LEFT, null),
                        new Commands.SignerAssignment(username, BOX_RIGHT, null)),
                WorkflowType.SEQUENTIAL, null, "surat.pdf", Fixtures.pdf(1));
        Document doc = signingService.submit(cmd, null, "siakad", "10.0.0.1").document();

        page.navigate(signUrl("/dokumen"));
        assertThat(page.locator("[data-stage=WAITING_FOR_EARLIER]")).containsText("Surat Tugas Bersama");
        page.navigate(signUrl("/dokumen/" + doc.getId()));
        assertThat(page.locator("form[action$=tandatangan]")).hasCount(0);

        signingService.sign(doc.getId(), first.getUsername(), SigningService.READ_STATEMENT, "10.0.0.2");
        await().atMost(Duration.ofSeconds(20)).until(() -> Mailbox.to(email).stream()
                .anyMatch(mail -> mail.subject().equals("Menunggu tanda tangan: Surat Tugas Bersama")));
        page.navigate(signUrl("/dokumen"));
        assertThat(page.locator("[data-stage=YOUR_TURN]")).containsText("Surat Tugas Bersama");
    }

    /** An appointment whose term starts later is listed, not activated; no certificate before the term. */
    @Test
    void upcomingTermIsNotActivated() {
        register(LocalDate.now().plusDays(10));
        page.navigate(signUrl("/aktivasi"));
        login("sub-" + username, email, true, "test.local");

        page.waitForURL("**/aktivasi**");
        assertThat(page.locator("[data-position=not-in-term]")).containsText("Wakil Ketua I");
        assertThat(page.locator("[data-position=pending]")).hasCount(0);
    }

    @Test
    void refusesUnregisteredUnverifiedAndForeignAccounts() {
        page.navigate(signUrl("/dokumen"));
        login("sub-stranger-" + UUID.randomUUID(), "stranger." + UUID.randomUUID() + "@test.local", true, "test.local");
        assertThat(page.locator("[data-refusal=NOT_REGISTERED]")).isVisible();

        register(LocalDate.of(2024, 2, 19));
        page.navigate(signUrl("/dokumen"));
        login("sub-" + username, email, false, "test.local");
        assertThat(page.locator("[data-refusal=EMAIL_NOT_VERIFIED]")).isVisible();

        page.navigate(signUrl("/dokumen"));
        login("sub-" + username, email, true, null);
        assertThat(page.locator("[data-refusal=DOMAIN_NOT_ALLOWED]")).isVisible();

        page.navigate(signUrl("/dokumen"));
        login("sub-" + username, email, true, "other.example");
        assertThat(page.locator("[data-refusal=DOMAIN_NOT_ALLOWED]")).isVisible();
    }

    @Test
    void documentNotAddressedToTheOfficialIsNotFound() {
        registerAndActivate();
        var other = fixtures.activePersonalSigner("Dr. Lain, M.T.", "Ketua Program Studi", Set.of(letterType));
        var cmd = new Commands.Submit("siakad:surat:" + UUID.randomUUID(), letterType, "Bukan untuk Anda",
                new Commands.Subject("Mahasiswa Lain", "2021110002", "NIM"), LocalDate.of(2026, 11, 26),
                List.of(new Commands.SignerAssignment(other.getUsername(), BOX_RIGHT, null)),
                WorkflowType.SINGLE, null, "surat.pdf", Fixtures.pdf(1));
        Document doc = signingService.submit(cmd, null, "siakad", "10.0.0.1").document();

        assertThat(page.navigate(signUrl("/dokumen/" + doc.getId())).status()).isEqualTo(404);
        assertThat(page.navigate(signUrl("/dokumen/" + doc.getId() + "/halaman/1")).status()).isEqualTo(404);
        assertThat(page.navigate(signUrl("/dokumen/" + doc.getId() + "/pdf")).status()).isEqualTo(404);
    }

    // ---------------------------------------------------------------- helpers

    /** Creates position {@code username} (Wakil Ketua I) and appoints {@code email} from a test SK. */
    private void register(LocalDate termStart) {
        var position = positionService.createPosition(new PositionService.NewPosition(username, "Wakil Ketua I",
                Set.of(letterType), Set.of(clientName)), "test", null);
        positionService.appoint(new PositionService.Appointment(position.getId(), email, "Endy Muhardin, S.T., M.E.",
                "2024020001", Optional.empty(), "003/SK-SDM/STMIK-TZK/II/2024", LocalDate.of(2024, 2, 19), termStart, LocalDate.now().plusYears(1),
                Fixtures.pdf(1), true, false), "test", null);
    }

    private List<Mailbox.Mail> activationNotices(String to) {
        return Mailbox.to(to).stream().filter(m -> m.subject().equals("Aktivasi penanda tangan: " + email)).toList();
    }

    private Mailbox.Mail activationNotice(String to) {
        return await().atMost(Duration.ofSeconds(20)).until(() -> activationNotices(to), l -> l.size() == 1)
                .getFirst();
    }

    /** Registers, logs in and activates; returns the TOTP secret. */
    private String registerAndActivate() {
        register(LocalDate.of(2024, 2, 19));
        page.navigate(signUrl("/aktivasi"));
        login("sub-" + username, email, true, "test.local");
        page.waitForURL("**/aktivasi**");
        String secret = page.locator("[data-totp-secret]").textContent().replace(" ", "");
        page.fill("#kode", Totp.code(secret, Totp.step(Instant.now())));
        page.check("input[name=setuju]");
        page.click("form.card button[type=submit]");
        assertThat(page.locator("[data-status=activated]")).isVisible();
        return secret;
    }

    private void login(String subject, String mail, boolean verified, String hd) {
        oidcLogin(subject, mail, verified, hd);
    }

    private Document submit(String title, String signer) {
        var cmd = new Commands.Submit("siakad:surat:" + UUID.randomUUID(), letterType, title,
                new Commands.Subject("Aisyah Putri Rahmawati", "2021110001", "NIM"), LocalDate.of(2026, 11, 26),
                List.of(new Commands.SignerAssignment(signer, BOX_RIGHT, null)),
                WorkflowType.SINGLE, null, "surat.pdf", Fixtures.pdf(1));
        return signingService.submit(cmd, apiClientRepository.findByName(clientName).orElseThrow(), clientName,
                "10.0.0.1").document();
    }
}
