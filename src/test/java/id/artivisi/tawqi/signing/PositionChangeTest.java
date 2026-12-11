package id.artivisi.tawqi.signing;

import static id.artivisi.tawqi.support.Fixtures.BOX_LEFT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.artivisi.tawqi.TawqiTestConfig;
import id.artivisi.tawqi.domain.AuditEntry;
import id.artivisi.tawqi.domain.Document;
import id.artivisi.tawqi.domain.DocumentStatus;
import id.artivisi.tawqi.domain.PositionHolder;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.domain.SignerCertificate;
import id.artivisi.tawqi.domain.WorkflowType;
import id.artivisi.tawqi.repository.AuditEntryRepository;
import id.artivisi.tawqi.repository.PositionHolderRepository;
import id.artivisi.tawqi.repository.SignerCertificateRepository;
import id.artivisi.tawqi.service.Commands;
import id.artivisi.tawqi.service.Exceptions.InvalidRequestException;
import id.artivisi.tawqi.service.Exceptions.NotPermittedException;
import id.artivisi.tawqi.service.PositionService;
import id.artivisi.tawqi.service.PublicVerificationService;
import id.artivisi.tawqi.service.PublicVerificationService.SignerView;
import id.artivisi.tawqi.service.SignerService;
import id.artivisi.tawqi.service.SigningService;
import id.artivisi.tawqi.service.VerificationService;
import id.artivisi.tawqi.support.Fixtures;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Changes to a holding that is not ended (manual §1.5, §1.6): name and title changes supersede
 * the certificate without ending the holding; NIP/NIDN corrections change nothing signed.
 * Documents signed before keep the name and title they were signed under.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TawqiTestConfig.class)
@ActiveProfiles("test")
class PositionChangeTest {

    private static final ZoneId JAKARTA = ZoneId.of("Asia/Jakarta");

    @Autowired
    private SigningService signingService;
    @Autowired
    private PositionService positionService;
    @Autowired
    private SignerService signerService;
    @Autowired
    private VerificationService verificationService;
    @Autowired
    private PublicVerificationService publicVerificationService;
    @Autowired
    private PositionHolderRepository holderRepository;
    @Autowired
    private SignerCertificateRepository certificateRepository;
    @Autowired
    private AuditEntryRepository auditRepository;
    @Autowired
    private Fixtures fixtures;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private TransactionTemplate tx;

    private String letterType;
    private Signer position;
    private PositionHolder holder;

    @BeforeEach
    void setUp() {
        letterType = fixtures.documentType("SURAT_PENGANTAR_MAGANG", "Surat Pengantar Magang");
        position = fixtures.activePersonalSigner("Ahmad Fauzi, M.Kom.", "Wakil Ketua I", Set.of(letterType));
        holder = holderRepository.findCurrent(position, LocalDate.now(JAKARTA), false).orElseThrow();
    }

    @Test
    void renamedHolderKeepsWaitingDocumentsAndSignsUnderTheNewNameAfterActivatingAgain() {
        Document before = signingService.sign(submit().getId(), position.getUsername(), SigningService.READ_STATEMENT, "10.0.0.2");
        Document waiting = submit();
        SignerCertificate oldCert = certificateRepository.findByHolderAndActiveTrue(holder).orElseThrow();

        positionService.renameHolder(holder.getId(), "Dr. Ahmad Fauzi, M.Kom.", "Gelar doktor, ijazah 2026",
                "admin@test.local", "10.0.0.9");

        SignerCertificate revoked = certificateRepository.findById(oldCert.getId()).orElseThrow();
        assertThat(revoked.isActive()).isFalse();
        assertThat(revoked.getRevocationReason()).startsWith("Nama diubah: ");
        assertThat(holderRepository.findById(holder.getId()).orElseThrow().isEnded()).isFalse();
        assertThat(signingService.document(waiting.getId()).getStatus()).isEqualTo(DocumentStatus.PENDING);
        assertThat(audit("PositionHolder", holder.getId(), "RENAMED").getDetails())
                .containsEntry("oldDisplayName", "Ahmad Fauzi, M.Kom.")
                .containsEntry("newDisplayName", "Dr. Ahmad Fauzi, M.Kom.")
                .containsEntry("supersededCertificate", oldCert.getCertificateSerial());
        assertThat(reactivationInvites()).isEqualTo(1);

        assertThatThrownBy(() -> signingService.sign(waiting.getId(), position.getUsername(), SigningService.READ_STATEMENT, "10.0.0.2"))
                .isInstanceOf(NotPermittedException.class)
                .hasMessageContaining("no active certificate");

        activateAgain();
        Document after = signingService.sign(waiting.getId(), position.getUsername(), SigningService.READ_STATEMENT, "10.0.0.2");

        assertThat(verificationService.verifyPdf(signingService.signedPdf(after)).signatures().getFirst()
                .signerSubject()).contains("CN=Dr. Ahmad Fauzi\\, M.Kom.");
        assertThat(signerOnVerifyPage(before)).isEqualTo(new SignerView("Ahmad Fauzi, M.Kom.", "Wakil Ketua I",
                signerOnVerifyPage(before).signedAt()));
        assertThat(signerOnVerifyPage(after).name()).isEqualTo("Dr. Ahmad Fauzi, M.Kom.");
    }

    @Test
    void renamedPositionSupersedesHolderCertificateAndKeepsOldTitleOnSignedDocuments() {
        Document before = signingService.sign(submit().getId(), position.getUsername(), SigningService.READ_STATEMENT, "10.0.0.2");
        SignerCertificate oldCert = certificateRepository.findByHolderAndActiveTrue(holder).orElseThrow();

        positionService.renamePosition(position.getId(), "Wakil Ketua Bidang Akademik", "Statuta 2026",
                "admin@test.local", "10.0.0.9");

        assertThat(certificateRepository.findById(oldCert.getId()).orElseThrow().getRevocationReason())
                .startsWith("Nama jabatan diubah: ");
        assertThat(audit("Signer", position.getId(), "POSITION_RENAMED").getDetails())
                .containsEntry("oldTitle", "Wakil Ketua I")
                .containsEntry("newTitle", "Wakil Ketua Bidang Akademik");
        assertThat(audit("PositionHolder", holder.getId(), "POSITION_RENAMED").getDetails())
                .containsEntry("supersededCertificate", oldCert.getCertificateSerial());

        activateAgain();
        Document after = signingService.sign(submit().getId(), position.getUsername(), SigningService.READ_STATEMENT, "10.0.0.2");

        assertThat(verificationService.verifyPdf(signingService.signedPdf(after)).signatures().getFirst()
                .signerSubject()).contains(titleAttribute("Wakil Ketua Bidang Akademik"));
        assertThat(signerOnVerifyPage(before).role()).isEqualTo("Wakil Ketua I");
        assertThat(signerOnVerifyPage(after).role()).isEqualTo("Wakil Ketua Bidang Akademik");
    }

    @Test
    void identifierCorrectionChangesNoCertificate() {
        SignerCertificate cert = certificateRepository.findByHolderAndActiveTrue(holder).orElseThrow();

        positionService.correctIdentifiers(holder.getId(), "1990010120260199", Optional.empty(),
                "Salah ketik NIP; bukan dosen", "admin@test.local", "10.0.0.9");

        PositionHolder corrected = holderRepository.findById(holder.getId()).orElseThrow();
        assertThat(corrected.getNip()).isEqualTo("1990010120260199");
        assertThat(corrected.getNidn()).isEmpty();
        assertThat(certificateRepository.findByHolderAndActiveTrue(holder).orElseThrow().getId())
                .isEqualTo(cert.getId());
        assertThat(audit("PositionHolder", holder.getId(), "IDENTIFIERS_CORRECTED").getDetails())
                .containsEntry("oldNip", "1990010120260101")
                .containsEntry("newNip", "1990010120260199")
                .containsEntry("oldNidn", "0101019001")
                .containsEntry("newNidn", "");
        assertThat(reactivationInvites()).isZero();

        assertThatThrownBy(() -> positionService.correctIdentifiers(holder.getId(), "1990010120260199",
                Optional.of("123"), "x", "admin@test.local", null))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("10 digits");
        assertThatThrownBy(() -> positionService.correctIdentifiers(holder.getId(), "1990010120260199",
                Optional.empty(), "x", "admin@test.local", null))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("unchanged");
    }

    private Document submit() {
        return signingService.submit(new Commands.Submit("siakad:surat:" + UUID.randomUUID(), letterType,
                "Surat Pengantar Magang", new Commands.Subject("Aisyah", "2021110001", "NIM"),
                LocalDate.of(2026, 11, 26), List.of(new Commands.SignerAssignment(position.getUsername(), BOX_LEFT, null)),
                WorkflowType.SINGLE, "https://siakad.test.local/api/tawqi/callback", "surat.pdf",
                Fixtures.pdf(1)), null, "siakad", "10.0.0.1").document();
    }

    /** What activation does after the certificate was superseded: a new key and certificate. */
    private void activateAgain() {
        tx.executeWithoutResult(status -> signerService.issueHolderCertificate(
                holderRepository.findById(holder.getId()).orElseThrow(), "test"));
    }

    /** Title (T, OID 2.5.4.12) as the subject string renders it: DER UTF8String in hex. */
    private static String titleAttribute(String title) {
        byte[] value = title.getBytes(StandardCharsets.UTF_8);
        return "2.5.4.12=#0c" + HexFormat.of().toHexDigits((byte) value.length) + HexFormat.of().formatHex(value);
    }

    private SignerView signerOnVerifyPage(Document doc) {
        return publicVerificationService.byToken(doc.getVerificationToken()).orElseThrow().signers().getFirst();
    }

    private AuditEntry audit(String entityType, UUID id, String action) {
        return auditRepository.findByEntityTypeAndEntityIdOrderByCreatedAtDesc(entityType, id).stream()
                .filter(e -> e.getAction().equals(action)).findFirst().orElseThrow();
    }

    private int reactivationInvites() {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM mail_outbox WHERE recipient = ? AND subject LIKE ?",
                Integer.class, position.getUsername() + "@test.local", "Aktivasi ulang%");
        return n;
    }
}
