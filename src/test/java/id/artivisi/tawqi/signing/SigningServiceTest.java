package id.artivisi.tawqi.signing;

import static id.artivisi.tawqi.support.Fixtures.BOX_LEFT;
import static id.artivisi.tawqi.support.Fixtures.BOX_MIDDLE;
import static id.artivisi.tawqi.support.Fixtures.BOX_RIGHT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.artivisi.tawqi.TawqiTestConfig;
import id.artivisi.tawqi.domain.ApiClient;
import id.artivisi.tawqi.domain.AuditEntry;
import id.artivisi.tawqi.domain.Document;
import id.artivisi.tawqi.domain.DocumentStatus;
import id.artivisi.tawqi.domain.MailMessage;
import id.artivisi.tawqi.domain.SignaturePlacement;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.domain.WorkflowType;
import id.artivisi.tawqi.repository.AuditEntryRepository;
import id.artivisi.tawqi.repository.MailMessageRepository;
import id.artivisi.tawqi.repository.SignerCertificateRepository;
import id.artivisi.tawqi.service.ApiClientService;
import id.artivisi.tawqi.service.Commands;
import id.artivisi.tawqi.service.Exceptions.ConflictException;
import id.artivisi.tawqi.service.Exceptions.InvalidRequestException;
import id.artivisi.tawqi.service.Exceptions.NotPermittedException;
import id.artivisi.tawqi.service.PositionService;
import id.artivisi.tawqi.service.SigningService;
import id.artivisi.tawqi.service.VerificationResult;
import id.artivisi.tawqi.service.VerificationService;
import id.artivisi.tawqi.support.Fixtures;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * Service-level signing flows against real PostgreSQL and OpenBao. HTTP contract tests are in
 * the api package; these cover the rules that hold regardless of entry point.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TawqiTestConfig.class)
@ActiveProfiles("test")
class SigningServiceTest {

    private static final ZoneId JAKARTA = ZoneId.of("Asia/Jakarta");
    private static final Commands.Subject STUDENT = new Commands.Subject("Aisyah", "2021110001", "NIM");

    @Autowired
    private SigningService signingService;
    @Autowired
    private VerificationService verificationService;
    @Autowired
    private AuditEntryRepository auditEntryRepository;
    @Autowired
    private Fixtures fixtures;
    @Autowired
    private ApiClientService apiClientService;
    @Autowired
    private SignerCertificateRepository certificateRepository;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PositionService positionService;
    @Autowired
    private MailMessageRepository mailRepository;

    private String letterType;
    private String memoType;
    private Signer kaprodi;
    private Signer wakilKetua;

    @BeforeEach
    void setUp() {
        letterType = fixtures.documentType("SURAT_PENGANTAR_MAGANG", "Surat Pengantar Magang");
        memoType = fixtures.documentType("MEMO", "Memo Akademik");
        kaprodi = fixtures.activePersonalSigner("Dr. Ahmad Fauzi, M.Kom.", "Ketua Program Studi SI", Set.of(letterType));
        wakilKetua = fixtures.activePersonalSigner("Dr. Siti Aminah", "Wakil Ketua I", Set.of(letterType, memoType));
    }

    @Test
    void sequentialSigningProducesTwoValidSignaturesAndOneQrCode() {
        Commands.Submit cmd = submit(letterType, WorkflowType.SEQUENTIAL, List.of(
                new Commands.SignerAssignment(kaprodi.getUsername(), BOX_LEFT, null),
                new Commands.SignerAssignment(wakilKetua.getUsername(), BOX_RIGHT, null)));
        Document doc = signingService.submit(cmd, null, "siakad", "10.0.0.1").document();
        assertThat(doc.getStatus()).isEqualTo(DocumentStatus.PENDING);
        assertThat(doc.getDocumentCode()).matches("TQ-\\d{4}-\\d{5}");
        assertThat(doc.getVerificationToken()).matches("[A-Za-z0-9_-]{22}");

        assertThatThrownBy(() -> signingService.sign(doc.getId(), wakilKetua.getUsername(), SigningService.READ_STATEMENT, "10.0.0.2"))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("earlier signer");

        signingService.sign(doc.getId(), kaprodi.getUsername(), SigningService.READ_STATEMENT, "10.0.0.2");
        Document signed = signingService.sign(doc.getId(), wakilKetua.getUsername(), SigningService.READ_STATEMENT, "10.0.0.3");
        assertThat(signed.getStatus()).isEqualTo(DocumentStatus.SIGNED);
        assertThat(signed.getSignedAt()).isNotNull();

        byte[] pdf = signingService.signedPdf(signed);
        VerificationResult result = verificationService.verifyPdf(pdf);
        assertThat(result.valid()).as(String.valueOf(result.problem())).isTrue();
        assertThat(result.signatures()).hasSize(2).allSatisfy(s -> {
            assertThat(s.signatureValid()).isTrue();
            assertThat(s.issuedByInstallationCa()).isTrue();
        });
        assertThat(result.signatures().get(0).signerSubject())
                .contains("CN=Dr. Ahmad Fauzi\\, M.Kom.").contains("O=Institut Uji");

        assertThat(Fixtures.readQrCode(pdf)).isEqualTo("https://verify.test.local/d/" + doc.getVerificationToken());
        assertThat(verificationService.verifyByToken(doc.getVerificationToken()).valid()).isTrue();
    }

    /** ANY_ORDER: everyone is asked on submission, signs in any order, all signatures validate. */
    @Test
    void anyOrderSignersSignInAnyOrder() {
        Signer ketua = fixtures.activePersonalSigner("Prof. Hasan", "Ketua", Set.of(letterType));
        Commands.Submit cmd = submit(letterType, WorkflowType.ANY_ORDER, List.of(
                new Commands.SignerAssignment(kaprodi.getUsername(), BOX_LEFT, null),
                new Commands.SignerAssignment(wakilKetua.getUsername(), BOX_RIGHT, null),
                new Commands.SignerAssignment(ketua.getUsername(), BOX_MIDDLE, null)));
        Document doc = signingService.submit(cmd, null, "siakad", "10.0.0.1").document();

        assertThat(mailRepository.findByDocumentIdOrderByCreatedAtAsc(doc.getId()))
                .filteredOn(m -> m.getKind() == MailMessage.Kind.SIGNATURE_REQUESTED)
                .hasSize(3);

        signingService.sign(doc.getId(), ketua.getUsername(), SigningService.READ_STATEMENT, "10.0.0.2");
        assertThat(signingService.sign(doc.getId(), kaprodi.getUsername(), SigningService.READ_STATEMENT, "10.0.0.3")
                .getStatus()).isEqualTo(DocumentStatus.PENDING);
        Document signed = signingService.sign(doc.getId(), wakilKetua.getUsername(), SigningService.READ_STATEMENT, "10.0.0.4");
        assertThat(signed.getStatus()).isEqualTo(DocumentStatus.SIGNED);

        byte[] pdf = signingService.signedPdf(signed);
        VerificationResult result = verificationService.verifyPdf(pdf);
        assertThat(result.valid()).as(String.valueOf(result.problem())).isTrue();
        assertThat(result.signatures()).hasSize(3).allSatisfy(s -> assertThat(s.signatureValid()).isTrue());
        // Signatures appear in the order applied; the QR code is in the first one applied.
        assertThat(result.signatures().get(0).signerSubject()).contains("CN=Prof. Hasan");
        assertThat(Fixtures.readQrCode(pdf)).isEqualTo("https://verify.test.local/d/" + doc.getVerificationToken());
        assertThat(verificationService.verifyByToken(doc.getVerificationToken()).valid()).isTrue();
    }

    @Test
    void anyOrderNeedsTwoSigners() {
        Commands.Submit cmd = submit(letterType, WorkflowType.ANY_ORDER,
                List.of(new Commands.SignerAssignment(kaprodi.getUsername(), BOX_LEFT, null)));
        assertThatThrownBy(() -> signingService.submit(cmd, null, "siakad", "10.0.0.1"))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("ANY_ORDER workflow takes two or more signers");
    }

    /** One rejection ends an ANY_ORDER document for every signer, including one who already signed. */
    @Test
    void anyOrderRejectionEndsTheDocument() {
        Signer ketua = fixtures.activePersonalSigner("Prof. Hasan", "Ketua", Set.of(letterType));
        Document doc = signingService.submit(submit(letterType, WorkflowType.ANY_ORDER, List.of(
                new Commands.SignerAssignment(kaprodi.getUsername(), BOX_LEFT, null),
                new Commands.SignerAssignment(wakilKetua.getUsername(), BOX_RIGHT, null),
                new Commands.SignerAssignment(ketua.getUsername(), BOX_MIDDLE, null))), null, "siakad", "10.0.0.1").document();

        signingService.sign(doc.getId(), kaprodi.getUsername(), SigningService.READ_STATEMENT, "10.0.0.2");
        assertThat(signingService.reject(doc.getId(), ketua.getUsername(), "Tanggal salah", "10.0.0.3").getStatus())
                .isEqualTo(DocumentStatus.REJECTED);
        assertThatThrownBy(() -> signingService.sign(doc.getId(), wakilKetua.getUsername(),
                SigningService.READ_STATEMENT, "10.0.0.4"))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("is REJECTED");
    }

    /** Two officials signing one ANY_ORDER document at the same moment: both signatures end up in the PDF. */
    @Test
    void concurrentAnyOrderSignaturesAreBothApplied() throws Exception {
        Document doc = signingService.submit(submit(letterType, WorkflowType.ANY_ORDER, List.of(
                new Commands.SignerAssignment(kaprodi.getUsername(), BOX_LEFT, null),
                new Commands.SignerAssignment(wakilKetua.getUsername(), BOX_RIGHT, null))), null, "siakad", "10.0.0.1")
                .document();

        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            List<Future<Document>> results = List.of(kaprodi, wakilKetua).stream()
                    .map(s -> pool.submit(() -> {
                        start.await();
                        return signingService.sign(doc.getId(), s.getUsername(), SigningService.READ_STATEMENT, "10.0.0.2");
                    }))
                    .toList();
            start.countDown();
            for (Future<Document> f : results) {
                f.get(60, TimeUnit.SECONDS);
            }
        }

        Document signed = signingService.document(doc.getId());
        assertThat(signed.getStatus()).isEqualTo(DocumentStatus.SIGNED);
        VerificationResult result = verificationService.verifyPdf(signingService.signedPdf(signed));
        assertThat(result.valid()).as(String.valueOf(result.problem())).isTrue();
        assertThat(result.signatures()).hasSize(2).allSatisfy(s -> assertThat(s.signatureValid()).isTrue());
    }

    /** The certificate of a personal signer expires at the end of the SK term, in the institution's zone. */
    @Test
    void personalCertificateExpiresAtTermEnd() {
        LocalDate termEnd = LocalDate.now(JAKARTA).plusYears(2);
        Signer signer = fixtures.activePersonalSigner("Dr. Rahmat", "Wakil Ketua II", Set.of(letterType),
                LocalDate.now(JAKARTA).minusYears(1), termEnd);

        assertThat(certificateRepository.findBySignerOrderByIssuedAtDesc(signer).getFirst().getExpiresAt())
                .isEqualTo(termEnd.plusDays(1).atStartOfDay(JAKARTA).toInstant().minusSeconds(1));
    }

    /** Signing needs the read-and-approve statement shown on the sign form, word for word. */
    @Test
    void signingWithoutTheReadStatementIsRefused() {
        Document doc = signingService.submit(submit(letterType, WorkflowType.SINGLE,
                List.of(new Commands.SignerAssignment(kaprodi.getUsername(), BOX_RIGHT, null))), null, "siakad", "10.0.0.1")
                .document();
        assertThatThrownBy(() -> signingService.sign(doc.getId(), kaprodi.getUsername(), "Saya setuju.", "10.0.0.2"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("read-and-approve statement");
        assertThat(signingService.document(doc.getId()).getStatus()).isEqualTo(DocumentStatus.PENDING);
    }

    /** The term in the SK is counted by the institution's date, not UTC: no holder in term until tomorrow. */
    @Test
    void positionWithoutHolderInTermIsRefused() {
        Signer signer = fixtures.activePersonalSigner("Dr. Rahmat", "Wakil Ketua II", Set.of(letterType),
                LocalDate.now(JAKARTA).plusDays(1), LocalDate.now(JAKARTA).plusYears(2));

        assertThatThrownBy(() -> signingService.submit(submit(letterType, WorkflowType.SINGLE,
                List.of(new Commands.SignerAssignment(signer.getUsername(), BOX_RIGHT, null))), null, "siakad",
                "10.0.0.1"))
                .isInstanceOf(NotPermittedException.class)
                .hasMessageContaining("has no holder in term on " + LocalDate.now(JAKARTA));
    }

    @Test
    void expiredCertificateIsRefused() {
        Document doc = signingService.submit(submit(letterType, WorkflowType.SINGLE,
                List.of(new Commands.SignerAssignment(kaprodi.getUsername(), BOX_RIGHT, null))), null, "siakad",
                "10.0.0.1").document();
        jdbc.update("UPDATE signer_certificates SET expires_at = now() - interval '1 minute' "
                + "WHERE signer_id = ? AND active", kaprodi.getId());

        assertThatThrownBy(() -> signingService.sign(doc.getId(), kaprodi.getUsername(), SigningService.READ_STATEMENT, "10.0.0.2"))
                .isInstanceOf(NotPermittedException.class)
                .hasMessageContaining("expired at");
        assertThat(signingService.document(doc.getId()).getStatus()).isEqualTo(DocumentStatus.PENDING);
    }

    /** The daily job rejects documents still waiting for a holder whose term ended yesterday. */
    @Test
    void documentsWaitingAfterTermEndAreRejected() {
        Signer signer = fixtures.activePersonalSigner("Dr. Rahmat", "Wakil Ketua II", Set.of(letterType));
        Document doc = signingService.submit(submit(letterType, WorkflowType.SINGLE,
                List.of(new Commands.SignerAssignment(signer.getUsername(), BOX_RIGHT, null))), null, "siakad",
                "10.0.0.1").document();
        LocalDate yesterday = LocalDate.now(JAKARTA).minusDays(1);
        jdbc.update("UPDATE position_holders SET term_start = ?, term_end = ? WHERE signer_id = ?",
                yesterday.minusYears(1), yesterday, signer.getId());

        assertThat(positionService.rejectWaitingForTermsOver()).isGreaterThanOrEqualTo(1);
        assertThat(signingService.document(doc.getId()).getStatus()).isEqualTo(DocumentStatus.REJECTED);
        assertThat(jdbc.queryForMap("SELECT rejection_kind, rejection_reason FROM signing_requests sr "
                + "JOIN signing_workflows w ON w.id = sr.workflow_id WHERE w.document_id = ?", doc.getId()))
                .containsEntry("rejection_kind", "TERM_ENDED")
                .containsEntry("rejection_reason", "Masa jabatan berakhir " + yesterday);
        assertThat(positionService.rejectWaitingForTermsOver()).isZero();
    }

    @Test
    void modificationAfterSigningIsDetected() {
        Document doc = signedSingle();
        byte[] pdf = signingService.signedPdf(doc);
        byte[] tampered = Arrays.copyOf(pdf, pdf.length + 20);
        System.arraycopy("\n% appended content\n".getBytes(), 0, tampered, pdf.length, 20);

        VerificationResult result = verificationService.verifyPdf(tampered);

        assertThat(result.valid()).isFalse();
        assertThat(result.problem()).isEqualTo(VerificationResult.Problem.MODIFIED_AFTER_SIGNING);
    }

    /**
     * A signed PDF rewritten as a whole (macOS Preview saves this way) keeps its signature
     * dictionary, but the byte range then points at ordinary content. That is a broken signature,
     * not an unreadable file.
     */
    @Test
    void rewrittenPdfIsAnInvalidSignatureNotUnreadable() {
        Document doc = signedSingle();
        byte[] pdf = signingService.signedPdf(doc);
        int headerEnd = new String(pdf, 0, 64, StandardCharsets.ISO_8859_1).indexOf('\n') + 1;
        byte[] padding = "% rewritten by another application\n".repeat(8).getBytes();
        byte[] rewritten = new byte[pdf.length + padding.length];
        System.arraycopy(pdf, 0, rewritten, 0, headerEnd);
        System.arraycopy(padding, 0, rewritten, headerEnd, padding.length);
        System.arraycopy(pdf, headerEnd, rewritten, headerEnd + padding.length, pdf.length - headerEnd);

        VerificationResult result = verificationService.verifyPdf(rewritten);

        assertThat(result.valid()).isFalse();
        assertThat(result.problem()).isEqualTo(VerificationResult.Problem.INVALID_SIGNATURE);
    }

    @Test
    void signerMustBeAllowedForDocumentType() {
        Commands.Submit cmd = submit(memoType, WorkflowType.SINGLE,
                List.of(new Commands.SignerAssignment(kaprodi.getUsername(), BOX_RIGHT, null)));

        assertThatThrownBy(() -> signingService.submit(cmd, null, "siakad", "10.0.0.1"))
                .isInstanceOf(NotPermittedException.class)
                .hasMessageContaining("not allowed to sign document type MEMO");
    }

    @Test
    void institutionalSignerCannotBeAssignedToPortalWorkflow() {
        Signer kiosk = fixtures.activeInstitutionalSigner("Layanan Akademik Mandiri", "Bagian Akademik", Set.of(letterType));
        Commands.Submit cmd = submit(letterType, WorkflowType.SINGLE,
                List.of(new Commands.SignerAssignment(kiosk.getUsername(), BOX_RIGHT, null)));

        assertThatThrownBy(() -> signingService.submit(cmd, null, "siakad", "10.0.0.1"))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("institutional signer");
    }

    @Test
    void placementOutsidePageIsRejected() {
        SignaturePlacement offPage = new SignaturePlacement(-1, 500, 90, 180, 70);
        Commands.Submit cmd = submit(letterType, WorkflowType.SINGLE,
                List.of(new Commands.SignerAssignment(kaprodi.getUsername(), offPage, null)));

        assertThatThrownBy(() -> signingService.submit(cmd, null, "siakad", "10.0.0.1"))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("does not fit page");
    }

    @Test
    void resubmissionIsIdempotentAndChangedContentConflicts() {
        Commands.Submit cmd = submit(letterType, WorkflowType.SINGLE,
                List.of(new Commands.SignerAssignment(kaprodi.getUsername(), BOX_RIGHT, null)));
        SigningService.Submission first = signingService.submit(cmd, null, "siakad", "10.0.0.1");
        SigningService.Submission again = signingService.submit(cmd, null, "siakad", "10.0.0.1");

        assertThat(first.created()).isTrue();
        assertThat(again.created()).isFalse();
        assertThat(again.document().getId()).isEqualTo(first.document().getId());

        Commands.Submit changed = new Commands.Submit(cmd.externalReference(), cmd.documentType(), "Another title",
                cmd.subject(), cmd.issueDate(), cmd.signers(), cmd.workflow(), cmd.callbackUrl(),
                cmd.originalFilename(), cmd.pdf());
        assertThatThrownBy(() -> signingService.submit(changed, null, "siakad", "10.0.0.1"))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void signNowSignsWithInstitutionalKeyAndAuditsRequester() {
        Signer kiosk = fixtures.activeInstitutionalSigner("Layanan Akademik Mandiri", "Bagian Akademik", Set.of(letterType));
        Commands.SignNow cmd = signNow(kiosk.getUsername(), letterType);

        ApiClient client = kioskClient(kiosk);
        Document doc = signingService.signNow(cmd, client, "10.0.0.9").document();

        assertThat(doc.getStatus()).isEqualTo(DocumentStatus.SIGNED);
        VerificationResult result = verificationService.verifyPdf(signingService.signedPdf(doc));
        assertThat(result.valid()).isTrue();
        assertThat(result.signatures().getFirst().signerSubject())
                .contains("CN=Layanan Akademik Mandiri").contains("OU=Bagian Akademik");

        List<AuditEntry> audit = auditEntryRepository.findByEntityTypeAndEntityIdOrderByCreatedAtDesc("Document", doc.getId());
        assertThat(audit).singleElement().satisfies(e -> {
            assertThat(e.getAction()).isEqualTo("SIGNED_UNATTENDED");
            assertThat(e.getActor()).isEqualTo(client.getName());
            assertThat(e.getIpAddress()).isEqualTo("10.0.0.9");
            assertThat(e.getDetails()).containsEntry("requestedByUser", "2021110001")
                    .containsEntry("requestedByUnit", "kiosk-01")
                    .containsKeys("originalSha256", "signedSha256");
        });

        SigningService.Submission repeat = signingService.signNow(cmd, client, "10.0.0.9");
        assertThat(repeat.created()).isFalse();
        assertThat(repeat.document().getId()).isEqualTo(doc.getId());
    }

    @Test
    void signNowRefusesDocumentTypeOutsideAllowList() {
        Signer kiosk = fixtures.activeInstitutionalSigner("Layanan Akademik Mandiri", "Bagian Akademik", Set.of(letterType));

        assertThatThrownBy(() -> signingService.signNow(signNow(kiosk.getUsername(), memoType), kioskClient(kiosk), "10.0.0.9"))
                .isInstanceOf(NotPermittedException.class);
    }

    @Test
    void signNowRefusesPersonalSigner() {
        assertThatThrownBy(() -> signingService.signNow(signNow(kaprodi.getUsername(), letterType), kioskClient(kaprodi), "10.0.0.9"))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("not an institutional signer");
    }

    @Test
    void rejectAndRevoke() {
        Document pending = signingService.submit(submit(letterType, WorkflowType.SINGLE,
                List.of(new Commands.SignerAssignment(kaprodi.getUsername(), BOX_RIGHT, null))), null, "siakad", "10.0.0.1").document();
        Document rejected = signingService.reject(pending.getId(), kaprodi.getUsername(), "Nama perusahaan salah", "10.0.0.2");
        assertThat(rejected.getStatus()).isEqualTo(DocumentStatus.REJECTED);
        assertThatThrownBy(() -> signingService.revoke(pending.getId(), "x", "siakad", "10.0.0.1"))
                .isInstanceOf(ConflictException.class);

        Document signed = signedSingle();
        Document revoked = signingService.revoke(signed.getId(), "Diterbitkan ulang", "siakad", "10.0.0.1");
        assertThat(revoked.getStatus()).isEqualTo(DocumentStatus.REVOKED);
        assertThat(revoked.getRevocationReason()).isEqualTo("Diterbitkan ulang");
        assertThat(revoked.getRevokedAt()).isNotNull();
        assertThat(signingService.signedPdf(revoked)).isNotEmpty();
    }

    private ApiClient kioskClient(Signer institutional) {
        return apiClientService.create("kiosk-api-" + UUID.randomUUID().toString().substring(0, 8),
                Set.of(letterType), Set.of(institutional.getUsername()), "test").client();
    }

    private Document signedSingle() {
        Document doc = signingService.submit(submit(letterType, WorkflowType.SINGLE,
                List.of(new Commands.SignerAssignment(kaprodi.getUsername(), BOX_RIGHT, null))), null, "siakad", "10.0.0.1").document();
        return signingService.sign(doc.getId(), kaprodi.getUsername(), SigningService.READ_STATEMENT, "10.0.0.2");
    }

    private static Commands.Submit submit(String type, WorkflowType workflow, List<Commands.SignerAssignment> signers) {
        return new Commands.Submit("siakad:surat:" + UUID.randomUUID(), type, "Surat Pengantar Magang - PT Contoh",
                STUDENT, LocalDate.of(2026, 11, 26), signers, workflow,
                "https://siakad.test.local/api/tawqi/callback", "surat.pdf", Fixtures.pdf(2));
    }

    private static Commands.SignNow signNow(String institutionalKey, String type) {
        return new Commands.SignNow("kiosk:kiosk-01:" + UUID.randomUUID() + ":1", type, "Surat Aktif Kuliah",
                STUDENT, LocalDate.of(2026, 11, 26), institutionalKey,
                new Commands.RequestedBy("2021110001", "kiosk-01"), BOX_RIGHT, "surat.pdf", Fixtures.pdf(1));
    }
}
