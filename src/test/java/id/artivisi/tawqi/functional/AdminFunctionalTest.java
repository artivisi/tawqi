package id.artivisi.tawqi.functional;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static id.artivisi.tawqi.support.Fixtures.BOX_RIGHT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.options.FilePayload;
import id.artivisi.tawqi.config.BuildVersion;
import id.artivisi.tawqi.domain.Document;
import id.artivisi.tawqi.domain.DocumentStatus;
import id.artivisi.tawqi.domain.MailMessage;
import id.artivisi.tawqi.domain.PortalAccount;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.domain.RejectionKind;
import id.artivisi.tawqi.domain.SigningRequestStatus;
import id.artivisi.tawqi.domain.WorkflowType;
import id.artivisi.tawqi.repository.AuditEntryRepository;
import id.artivisi.tawqi.repository.MailMessageRepository;
import id.artivisi.tawqi.repository.PortalAccountRepository;
import id.artivisi.tawqi.repository.PositionHolderRepository;
import id.artivisi.tawqi.repository.SignerCertificateRepository;
import id.artivisi.tawqi.repository.SignerRepository;
import id.artivisi.tawqi.repository.SigningRequestRepository;
import id.artivisi.tawqi.service.AdminService;
import id.artivisi.tawqi.service.Commands;
import id.artivisi.tawqi.service.OpenBaoPkiService;
import id.artivisi.tawqi.service.PositionService;
import id.artivisi.tawqi.service.SignerService;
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
 * container stands in for Google), creates positions, appoints and ends holders from the SK,
 * issues API keys, revokes documents, reads the audit log and retries delivery.
 * Screenshots taken here are the ones the manual shows.
 */
class AdminFunctionalTest extends PlaywrightTestBase {

    @Autowired
    private AdminService adminService;
    @Autowired
    private BuildVersion build;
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

    @Autowired
    private SignerService signerService;
    @Autowired
    private PositionHolderRepository holderRepository;
    @Autowired
    private SigningRequestRepository signingRequestRepository;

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

    /** The admin pages name the running build, the public verify pages do not. */
    @Test
    void signedInPagesShowTheRunningBuild() {
        loginAsAdmin();
        page.navigate(signUrl("/admin/sistem"));
        assertThat(page.locator("[data-build-version]")).containsText(build.label());
        assertThat(page.locator("[data-build-version]")).containsText(build.commit());
        page.navigate(verifyUrl("/verify"));
        assertThat(page.locator("[data-build-version]")).hasCount(0);
        assertThat(page.locator("body")).not().containsText(build.commit());
    }

    /** Manual §1: create a position, appoint its holder from the SK PDF; the invitation goes out. */
    @Test
    void createPositionAndAppointHolder() throws Exception {
        String email = "kaak." + id + "@test.local";
        String code = "kaak-" + id;
        loginAsAdmin();
        assertThat(page.locator("[data-tile=without-holder]")).isVisible();

        page.navigate(signUrl("/admin/jabatan/baru"));
        page.fill("#title", "Kepala Bagian Administrasi Akademik dan Kemahasiswaan");
        page.fill("#code", code);
        page.check("input[name=documentTypes][value=" + letterType + "]");
        page.click("form[action$='/admin/jabatan'] button[type=submit]");

        assertThat(page.locator("[data-flash=done]")).containsText("Tetapkan pemegangnya");
        assertThat(page.locator("h1 [data-state]")).hasAttribute("data-state", "NO_HOLDER");

        byte[] sk = Fixtures.pdf(1);
        page.setInputFiles("#skFile", new FilePayload("sk-009.pdf", "application/pdf", sk));
        page.fill("#email", email);
        page.fill("#displayName", "Wahyudin, S.Kom., M.E.");
        page.fill("#nip", "2024020009");
        page.fill("#nidn", "0412058801");
        page.fill("#skNumber", "009/SK-SDM/STMIK-TZK/II/2024");
        page.fill("#skDate", "2024-02-19");
        page.fill("#termStart", "2024-02-19");
        page.fill("#termEnd", LocalDate.now().plusYears(1).toString());
        page.check("input[name=emailNamedInSk]");
        page.click("[data-section=appoint] button[type=submit]");

        assertThat(page.locator("[data-flash=done]")).containsText("Undangan aktivasi dikirim ke " + email);
        assertThat(page.locator("tr[data-holder='" + email + "'] [data-state]"))
                .hasAttribute("data-state", "AWAITING_ACTIVATION");
        assertThat(page.locator("h1 [data-state]")).hasAttribute("data-state", "AWAITING_ACTIVATION");
        assertThat(page.locator("tr[data-holder='" + email + "'] [data-field=nip]"))
                .hasText("NIP 2024020009 · NIDN 0412058801");
        assertThat(await().atMost(Duration.ofSeconds(20)).until(() -> Mailbox.to(email), m -> !m.isEmpty())
                .getFirst().subject()).startsWith("Aktivasi tanda tangan elektronik");
        assertThat(page.locator("tr[data-action=APPOINTED]")).containsText(Commands.sha256Hex(sk));

        String href = page.locator("tr[data-holder='" + email + "'] a[href$='sk.pdf']").getAttribute("href");
        var download = Http.client(port, SIGN_HOST).get().uri(href).header("Cookie", sessionCookie()).retrieve()
                .toEntity(byte[].class);
        assertThat(download.getHeaders().getContentType().toString()).isEqualTo("application/pdf");
        assertThat(download.getBody()).isEqualTo(sk);
    }

    /** A second holder whose term overlaps the current one is refused with the reason. */
    @Test
    void overlappingAppointmentIsRefused() {
        Signer position = fixtures.activePersonalSigner("Dr. Lama, M.T.", "Ketua Program Studi", Set.of(letterType));
        loginAsAdmin();
        page.navigate(signUrl("/admin/penanda-tangan/" + position.getId()));
        page.setInputFiles("#skFile", new FilePayload("sk.pdf", "application/pdf", Fixtures.pdf(1)));
        page.fill("#email", "baru." + id + "@test.local");
        page.fill("#displayName", "Dr. Baru, M.T.");
        page.fill("#nip", "2026010020");
        page.fill("#skNumber", "020/SK/2026");
        page.fill("#skDate", LocalDate.now().toString());
        page.fill("#termStart", LocalDate.now().toString());
        page.fill("#termEnd", LocalDate.now().plusYears(4).toString());
        page.check("input[name=emailNamedInSk]");
        page.click("[data-section=appoint] button[type=submit]");

        assertThat(page.locator("[data-flash=error]")).containsText("overlaps Dr. Lama, M.T.");
        assertThat(page.locator("#displayName")).hasValue("Dr. Baru, M.T.");
    }

    /** An admin appointing themselves is allowed and recorded as SELF_ACTION on their account. */
    @Test
    void selfActionIsRecorded() {
        Signer position = tx.execute(s -> adminService.createPosition(new PositionService.NewPosition(
                "self-" + id, "Ketua Program Studi", Set.of(letterType), Set.of()), "test", null));
        loginAsAdmin();
        page.navigate(signUrl("/admin/penanda-tangan/" + position.getId()));
        page.setInputFiles("#skFile", new FilePayload("sk.pdf", "application/pdf", Fixtures.pdf(1)));
        page.fill("#email", adminEmail);
        page.fill("#displayName", "Admin Uji");
        page.fill("#nip", "2026010030");
        page.fill("#skNumber", "030/SK/2026");
        page.fill("#skDate", LocalDate.now().toString());
        page.fill("#termStart", LocalDate.now().toString());
        page.fill("#termEnd", LocalDate.now().plusYears(4).toString());
        page.check("input[name=emailNamedInSk]");
        page.click("[data-section=appoint] button[type=submit]");
        assertThat(page.locator("[data-flash=done]")).isVisible();

        PortalAccount self = accountRepository.findByEmail(adminEmail).orElseThrow();
        page.navigate(signUrl("/admin/pejabat/" + self.getId()));
        assertThat(page.locator("tr[data-action=SELF_ACTION]")).containsText("HOLDER_APPOINTED");
    }

    /**
     * Manual §2: ending a holder revokes the certificate (CRL) and rejects the documents waiting
     * for it; the next holder of the same code receives new submissions.
     */
    @Test
    void endingHolderRevokesCertificateAndHandsOver() {
        Signer position = fixtures.activePersonalSigner("Dr. Lama, M.T.", "Ketua Program Studi", Set.of(letterType));
        String serial = certificateRepository.findBySignerOrderByIssuedAtDesc(position).getFirst()
                .getCertificateSerial();
        Document waiting = signingService.submit(submit(position, "Menunggu " + id), null, "siakad", "10.0.0.1")
                .document();
        loginAsAdmin();

        page.navigate(signUrl("/admin/penanda-tangan/" + position.getId()));
        assertThat(page.locator("h1 [data-state]")).hasAttribute("data-state", "ACTIVE");
        page.click("[data-section=holders] details:has(form[action$=akhiri]) summary");
        page.fill("[data-section=holders] form[action$=akhiri] textarea[name=reason]", "Diganti, SK 021/SK/2026");
        page.click("[data-section=holders] form[action$=akhiri] button[type=submit]");

        assertThat(page.locator("[data-flash=done]")).isVisible();
        assertThat(page.locator("[data-section=holders] [data-state]")).hasAttribute("data-state", "ENDED");
        assertThat(page.locator("h1 [data-state]")).hasAttribute("data-state", "NO_HOLDER");
        assertThat(page.locator("[data-certificate=revoked]")).containsText("Diganti");
        assertThat(crlSerials()).contains(new BigInteger(serial.replace(":", "").replace("-", ""), 16));
        assertThat(signingService.document(waiting.getId()).getStatus()).isEqualTo(DocumentStatus.REJECTED);
        RejectionKind kind = tx.execute(st -> signingRequestRepository.findByHolderAndStatus(
                holderRepository.findBySignerOrderByTermStartDesc(position).getFirst(), SigningRequestStatus.REJECTED)
                .getFirst().getRejectionKind());
        assertThat(kind).isEqualTo(RejectionKind.HOLDER_ENDED);

        var next = fixtures.appoint(position, "baru." + id + "@test.local", "Dr. Baru, M.T.", LocalDate.now(),
                LocalDate.now().plusYears(4));
        signerService.issueHolderCertificate(next, "test");
        Document resubmitted = signingService.submit(submit(position, "Kirim ulang " + id), null, "siakad",
                "10.0.0.1").document();
        signingService.sign(resubmitted.getId(), position.getUsername(), SigningService.READ_STATEMENT, "10.0.0.2");
        assertThat(signingService.document(resubmitted.getId()).getStatus()).isEqualTo(DocumentStatus.SIGNED);
        List<UUID> signedByNext = tx.execute(st -> signingRequestRepository.findByHolderAndStatus(
                holderRepository.findById(next.getId()).orElseThrow(), SigningRequestStatus.SIGNED)
                .stream().map(r -> r.getWorkflow().getDocument().getId()).toList());
        assertThat(signedByNext).containsExactly(resubmitted.getId());
    }

    /** Manual §1.5, §1.6: corrections and renames keep the holding; renames supersede the certificate. */
    @Test
    void correctAndRenameKeepTheHolding() {
        Signer position = fixtures.activePersonalSigner("Lama, M.T.", "Wakil Ketua I", Set.of(letterType));
        Document waiting = signingService.submit(submit(position, "Menunggu " + id), null, "siakad", "10.0.0.1")
                .document();
        loginAsAdmin();
        page.navigate(signUrl("/admin/penanda-tangan/" + position.getId()));

        page.click("[data-section=holders] details:has(form[action$=nip]) summary");
        page.fill("[data-section=holders] form[action$=nip] input[name=nip]", "1990010120260155");
        page.fill("[data-section=holders] form[action$=nip] input[name=nidn]", "");
        page.fill("[data-section=holders] form[action$=nip] textarea[name=reason]", "Salah ketik NIP");
        page.click("[data-section=holders] form[action$=nip] button[type=submit]");
        assertThat(page.locator("[data-flash=done]")).isVisible();
        assertThat(page.locator("[data-section=holders] [data-field=nip]")).hasText("NIP 1990010120260155");
        assertThat(page.locator("[data-certificate=active]")).hasCount(1);

        page.click("[data-section=holders] details:has(form[action$=nama]) summary");
        page.fill("[data-section=holders] form[action$=nama] input[name=displayName]", "Dr. Lama, M.T.");
        page.fill("[data-section=holders] form[action$=nama] textarea[name=reason]", "Gelar doktor");
        page.click("[data-section=holders] form[action$=nama] button[type=submit]");
        assertThat(page.locator("[data-flash=done]")).isVisible();
        assertThat(page.locator("[data-section=holders] [data-holder] a").first()).hasText("Dr. Lama, M.T.");
        assertThat(page.locator("[data-certificate=revoked]")).containsText("Nama diubah: Gelar doktor");
        assertThat(page.locator("[data-certificate=active]")).hasCount(0);

        page.fill("[data-section=rename-position] input[name=title]", "Wakil Ketua Bidang Akademik");
        page.fill("[data-section=rename-position] textarea[name=reason]", "Statuta 2026");
        page.click("[data-section=rename-position] button[type=submit]");
        assertThat(page.locator("[data-flash=done]")).isVisible();
        assertThat(page.locator("h1")).containsText("Wakil Ketua Bidang Akademik");
        assertThat(page.locator("[data-section=holders] [data-state=ENDED]")).hasCount(0);
        assertThat(signingService.document(waiting.getId()).getStatus()).isEqualTo(DocumentStatus.PENDING);
    }

    private Commands.Submit submit(Signer position, String title) {
        return new Commands.Submit("siakad:surat:" + UUID.randomUUID(), letterType, title,
                new Commands.Subject("Aisyah Putri Rahmawati", "2021110001", "NIM"), LocalDate.of(2026, 11, 26),
                List.of(new Commands.SignerAssignment(position.getUsername(), BOX_RIGHT, null)),
                WorkflowType.SINGLE, null, "surat.pdf", Fixtures.pdf(1));
    }

    /** Manual §3.2: the API key is shown once; a new key replaces the old one at once. */
    @Test
    void applicationKeyIsShownOnceAndReplaced() {
        String code = "UJI_" + id.toUpperCase().replaceAll("[^A-Z0-9]", "X");
        loginAsAdmin();
        page.navigate(signUrl("/admin/key-institusi/baru"));
        assertThat(page.locator("aside.guide")).containsText("Apa itu tanda tangan otomatis?");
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
        var cmd = new Commands.Submit("siakad:surat:" + UUID.randomUUID(), letterType, "Surat Pengantar " + id,
                new Commands.Subject("Aisyah Putri Rahmawati", "2021110001", "NIM"), LocalDate.of(2026, 11, 26),
                List.of(new Commands.SignerAssignment(signer.getUsername(), BOX_RIGHT, null)),
                WorkflowType.SINGLE, null, "surat.pdf", Fixtures.pdf(1));
        Document doc = signingService.submit(cmd, null, "siakad", "10.0.0.1").document();
        signingService.sign(doc.getId(), signer.getUsername(), SigningService.READ_STATEMENT, "10.0.0.2");
        loginAsAdmin();

        page.navigate(signUrl("/admin/dokumen?q=" + doc.getDocumentCode()));
        page.click("[data-document='" + doc.getDocumentCode() + "'] a");
        page.fill("#reason", "Diterbitkan ulang dengan nama perusahaan yang benar");
        page.click("form[action$=cabut] button[type=submit]");

        assertThat(page.locator("h1 [data-status]")).hasAttribute("data-status", "REVOKED");
        assertThat(signingService.document(doc.getId()).getStatus()).isEqualTo(DocumentStatus.REVOKED);

        page.navigate(signUrl("/admin/audit?aktor=" + adminEmail));
        assertThat(page.locator("tr[data-action=REVOKED]")).containsText("Diterbitkan ulang");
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
        String officialEmail = holderEmail(official);
        page.navigate(signUrl("/dokumen"));
        oidcLogin("sub-" + officialEmail, officialEmail, true, "test.local");
        assertThat(page.navigate(signUrl("/admin")).status()).isEqualTo(403);
        assertThat(page.navigate(signUrl("/admin/pejabat")).status()).isEqualTo(403);
        assertThat(page.locator("[data-needed-role]")).hasAttribute("data-needed-role", "ADMIN");
        assertThat(page.locator("[data-needed-role]")).containsText("tidak memiliki peran tersebut");
        assertThat(page.locator("button[name=peran]")).hasCount(0);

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
        String email = holderEmail(official);
        adminService.grantAdmin(email, "test", null);
        page.navigate(signUrl("/"));
        oidcLogin("sub-" + email, email, true, "test.local");

        assertThat(page.locator(".role-switch")).hasAttribute("data-active-role", "SIGNER");
        assertThat(page.navigate(signUrl("/admin")).status()).isEqualTo(403);

        page.navigate(signUrl("/aktivasi"));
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

    /**
     * An admin who appoints themselves gets the official role in the running session: the role
     * switch appears at once and leads to activation, with no new login.
     */
    @Test
    void adminAppointingThemselvesActivatesWithoutNewLogin() {
        Signer position = adminService.createPosition(new PositionService.NewPosition("waket1-" + id, "Wakil Ketua I",
                Set.of(letterType), Set.of()), "test", null);
        loginAsAdmin();
        assertThat(page.locator(".role-switch")).hasCount(0);

        page.navigate(signUrl("/admin/penanda-tangan/" + position.getId()));
        page.setInputFiles("#skFile", new FilePayload("sk-uji.pdf", "application/pdf", Fixtures.pdf(1)));
        page.fill("#email", adminEmail);
        page.fill("#displayName", "Endy Muhardin");
        page.fill("#nip", "UJI-0001");
        page.fill("#skNumber", "UJI/001/SK/STMIK-TZ/XII/2026");
        page.fill("#skDate", LocalDate.now().toString());
        page.fill("#termStart", LocalDate.now().toString());
        page.fill("#termEnd", LocalDate.now().plusMonths(2).toString());
        page.check("input[name=emailNamedInSk]");
        page.click("[data-section=appoint] button[type=submit]");

        assertThat(page.locator("[data-flash=done]")).containsText("ubah peran ke Pejabat");
        assertThat(page.locator(".role-switch")).hasAttribute("data-active-role", "ADMIN");
        page.click(".role-switch button[value=SIGNER]");
        assertThat(page).hasURL(signUrl("/aktivasi"));
        assertThat(page.locator(".role-switch")).hasAttribute("data-active-role", "SIGNER");
    }

    /**
     * An admin appointed by someone else while signed in is refused the official's pages with a
     * page that names the needed role and offers the switch, instead of a generic error.
     */
    @Test
    void adminAppointedDuringSessionIsOfferedTheSwitch() {
        Signer position = adminService.createPosition(new PositionService.NewPosition("kaak-" + id,
                "Kepala Bagian Administrasi Akademik dan Kemahasiswaan", Set.of(letterType), Set.of()), "test", null);
        loginAsAdmin();
        fixtures.appoint(position, adminEmail, "Wahyudin", LocalDate.now(), LocalDate.now().plusMonths(2));

        assertThat(page.navigate(signUrl("/aktivasi")).status()).isEqualTo(403);
        assertThat(page.locator("[data-needed-role]")).hasAttribute("data-needed-role", "SIGNER");
        assertThat(page.locator("[data-needed-role]")).containsText("sedang bertindak sebagai Admin");
        page.click("button[name=peran][value=SIGNER]");
        assertThat(page).hasURL(signUrl("/aktivasi"));

        UUID accountId = accountRepository.findByEmail(adminEmail).orElseThrow().getId();
        assertThat(auditRepository.findByEntityTypeAndEntityIdOrderByCreatedAtDesc("PortalAccount", accountId))
                .extracting(e -> e.getAction()).contains("ROLE_SWITCHED");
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
        page.navigate(signUrl("/admin/pejabat"));
        assertThat(page.locator("[data-account='" + other + "']")).hasCount(0);

        page.navigate(signUrl("/admin/admin"));
        page.click("[data-admin='" + other + "'] button");
        assertThat(page.locator("[data-flash=done]")).containsText("Peran admin dicabut");
        assertThat(page.locator("[data-admin='" + other + "']")).hasCount(0);
        assertThat(accountRepository.findByEmail(other).orElseThrow().isAdmin()).isFalse();

        page.navigate(signUrl("/admin/sistem"));
        assertThat(page.locator("[data-section=clients]")).isVisible();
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

    /** Admin API token: issued on the page and shown once, works on the admin API, stops when revoked. */
    @Test
    void adminTokenIssuedUsedAndRevoked() {
        loginAsAdmin();
        page.navigate(signUrl("/admin/token-api"));
        page.fill("#token-label", "Claude Code, SK uji " + id);
        page.fill("#token-hours", "2");
        page.click("form[action$='/admin/token-api'] button[type=submit]");
        String token = page.locator("[data-secret=admin-token]").textContent().trim();
        assertThat(token).startsWith("tqa_");

        var api = Http.client(port, SIGN_HOST);
        assertThat(api.get().uri("/api/v1/admin/positions").header("Authorization", "Bearer " + token)
                .retrieve().toEntity(String.class).getStatusCode().value()).isEqualTo(200);

        page.navigate(signUrl("/admin/token-api"));
        page.locator("tr[data-token='" + token.substring(0, 12) + "'] button").click();
        assertThat(page.locator("[data-flash=done]")).containsText("Token dicabut.");
        assertThat(api.get().uri("/api/v1/admin/positions").header("Authorization", "Bearer " + token)
                .retrieve().toEntity(String.class).getStatusCode().value()).isEqualTo(401);
    }

    private void loginAsAdmin() {
        page.navigate(signUrl("/admin"));
        oidcLogin("sub-" + adminEmail, adminEmail, true, "test.local");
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

    private String holderEmail(Signer position) {
        return tx.execute(st -> signerRepository.findById(position.getId()).orElseThrow().getHolders().getFirst()
                .getPortalAccount().getEmail());
    }
}
