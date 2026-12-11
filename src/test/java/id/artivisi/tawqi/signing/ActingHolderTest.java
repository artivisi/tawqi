package id.artivisi.tawqi.signing;

import static id.artivisi.tawqi.support.Fixtures.BOX_RIGHT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import id.artivisi.tawqi.TawqiTestConfig;
import id.artivisi.tawqi.domain.Document;
import id.artivisi.tawqi.domain.PositionHolder;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.domain.WorkflowType;
import id.artivisi.tawqi.service.Commands;
import id.artivisi.tawqi.service.Exceptions.ConflictException;
import id.artivisi.tawqi.service.Exceptions.InvalidRequestException;
import id.artivisi.tawqi.service.Exceptions.NotPermittedException;
import id.artivisi.tawqi.service.SignerService;
import id.artivisi.tawqi.service.SigningService;
import id.artivisi.tawqi.service.VerificationResult;
import id.artivisi.tawqi.service.VerificationService;
import id.artivisi.tawqi.support.Fixtures;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/** A Plh (acting holder) stands in for the definitive holder and signs as "Plh. <title>". */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TawqiTestConfig.class)
@ActiveProfiles("test")
class ActingHolderTest {

    @Autowired
    private Fixtures fixtures;
    @Autowired
    private SignerService signerService;
    @Autowired
    private SigningService signingService;
    @Autowired
    private VerificationService verificationService;

    private String letterType;
    private Signer position;

    @BeforeEach
    void setUp() {
        letterType = fixtures.documentType("SURAT_PENGANTAR_MAGANG", "Surat Pengantar Magang");
        position = fixtures.activePersonalSigner("Dr. Siti Aminah", "Wakil Ketua I", Set.of(letterType));
    }

    @Test
    void actingHolderOverlapsTheDefinitiveHolderButNotAnotherActingOne() {
        LocalDate from = LocalDate.now().minusDays(1);
        LocalDate to = LocalDate.now().plusDays(10);
        PositionHolder plh = fixtures.appointActing(position, "plh1." + UUID.randomUUID() + "@test.local",
                "Ahmad Fauzi, M.Kom.", from, to);
        assertThat(plh.isActing()).isTrue();

        assertThatThrownBy(() -> fixtures.appointActing(position, "plh2." + UUID.randomUUID() + "@test.local",
                "Budi, M.T.", from, to)).isInstanceOf(ConflictException.class).hasMessageContaining("overlaps");
    }

    @Test
    void assignmentMustSayWhichHolderSignsWhenBothAreInTerm() {
        actingHolderActivated();
        var any = List.of(new Commands.SignerAssignment(position.getUsername(), BOX_RIGHT, null));
        assertThatThrownBy(() -> signingService.submit(submit(any), null, "siakad", "10.0.0.1"))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("which one signs");

        var definitiveOnly = List.of(new Commands.SignerAssignment(position.getUsername(), BOX_RIGHT, false));
        Document byDefinitive = signingService.submit(submit(definitiveOnly), null, "siakad", "10.0.0.1").document();
        signingService.sign(byDefinitive.getId(), position.getUsername(), SigningService.READ_STATEMENT, "10.0.0.2");
        assertThat(subject(byDefinitive)).contains("CN=Dr. Siti Aminah").contains(titleHex("Wakil Ketua I"))
                .doesNotContain(titleHex("Plh. "));

        var actingOnly = List.of(new Commands.SignerAssignment(position.getUsername(), BOX_RIGHT, true));
        Document byActing = signingService.submit(submit(actingOnly), null, "siakad", "10.0.0.1").document();
        signingService.sign(byActing.getId(), position.getUsername(), SigningService.READ_STATEMENT, "10.0.0.2");
        assertThat(subject(byActing)).contains("CN=Ahmad Fauzi").contains(titleHex("Plh. Wakil Ketua I"));
    }

    @Test
    void onlyOneHolderInTermNeedsNoChoiceAndAMissingKindIsRefused() {
        var any = List.of(new Commands.SignerAssignment(position.getUsername(), BOX_RIGHT, null));
        assertThat(signingService.submit(submit(any), null, "siakad", "10.0.0.1").document().getId()).isNotNull();
        var acting = List.of(new Commands.SignerAssignment(position.getUsername(), BOX_RIGHT, true));
        assertThatThrownBy(() -> signingService.submit(submit(acting), null, "siakad", "10.0.0.1"))
                .isInstanceOf(NotPermittedException.class).hasMessageContaining("no acting (Plh) holder");
    }

    /** The title attribute is printed by its OID and the DER value in hex; the value starts with tag 0c and a length. */
    private static String titleHex(String title) {
        return java.util.HexFormat.of().formatHex(title.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private PositionHolder actingHolderActivated() {
        PositionHolder plh = fixtures.appointActing(position, "plh." + UUID.randomUUID() + "@test.local",
                "Ahmad Fauzi, M.Kom.", LocalDate.now().minusDays(1), LocalDate.now().plusDays(10));
        signerService.issueHolderCertificate(plh, "test");
        return plh;
    }

    private String subject(Document signed) {
        byte[] pdf = signingService.signedPdf(signingService.document(signed.getId()));
        VerificationResult result = verificationService.verifyPdf(pdf);
        assertThat(result.valid()).as(String.valueOf(result.problem())).isTrue();
        return result.signatures().get(0).signerSubject();
    }

    private static Commands.Submit submit(List<Commands.SignerAssignment> signers) {
        return new Commands.Submit("siakad:surat:" + UUID.randomUUID(), "SURAT_PENGANTAR_MAGANG", "Surat",
                new Commands.Subject("Aisyah", "2021110001", "NIM"), LocalDate.of(2026, 11, 26), signers,
                WorkflowType.SINGLE, "https://siakad.test.local/api/tawqi/callback", "surat.pdf", Fixtures.pdf(2));
    }
}
