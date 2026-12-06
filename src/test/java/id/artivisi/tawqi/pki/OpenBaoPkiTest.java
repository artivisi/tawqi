package id.artivisi.tawqi.pki;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import id.artivisi.tawqi.TawqiTestConfig;
import id.artivisi.tawqi.service.CertificateInfo;
import id.artivisi.tawqi.service.PdfSignerService;
import id.artivisi.tawqi.service.OpenBaoPkiService;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.cert.X509Certificate;
import java.util.Map;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.bouncycastle.asn1.x500.X500Name;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.vault.VaultException;
import org.springframework.vault.core.VaultTemplate;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TawqiTestConfig.class)
@ActiveProfiles("test")
class OpenBaoPkiTest {

    @Autowired
    private OpenBaoPkiService openBaoPkiService;

    @Autowired
    private VaultTemplate openBaoTemplate;

    @Test
    void transitSignatureVerifiesWithTransitPublicKey() throws Exception {
        String keyName = openBaoPkiService.createTransitKey("pki-test-" + UUID.randomUUID());
        byte[] data = "test data to sign".getBytes();
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(data);

        byte[] signature = openBaoPkiService.signHash(keyName, hash);

        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(openBaoPkiService.getTransitPublicKey(keyName));
        verifier.update(data);
        assertTrue(verifier.verify(signature));
    }

    @Test
    void certificateCarriesRequestedSubjectAndTransitPublicKey() {
        String keyName = openBaoPkiService.createTransitKey("pki-test-" + UUID.randomUUID());
        X500Name subject = new X500Name("CN=Dr. Ahmad Fauzi\\, M.Kom.,T=Ketua Program Studi SI,O=Institut Uji");

        // A four-year term: longer than a year, within the intermediate's five years.
        Instant termEnd = Instant.now().plus(Duration.ofDays(4 * 365)).truncatedTo(ChronoUnit.SECONDS);
        CertificateInfo info = openBaoPkiService.issueCertificateForTransitKey(subject, keyName, termEnd);

        X509Certificate cert = PdfSignerService.parseCertificatePem(info.certificatePem());
        assertEquals(subject, X500Name.getInstance(cert.getSubjectX500Principal().getEncoded()));
        assertEquals(openBaoPkiService.getTransitPublicKey(keyName), cert.getPublicKey());
        assertEquals(termEnd, cert.getNotAfter().toInstant());
        assertEquals(termEnd, info.expiresAt());
        assertTrue(cert.getKeyUsage()[0], "digitalSignature");
        assertTrue(cert.getKeyUsage()[1], "nonRepudiation");
        X509Certificate issuer = PdfSignerService.parseCertificatePem(info.issuingCaPem());
        assertTrue(issuer.getSubjectX500Principal().getName().contains("O=Institut Uji"));
    }

    @Test
    void approleCannotUseAnotherInstitutionsMounts() {
        String other = TawqiTestConfig.OTHER_INSTITUTION_CODE;
        assertThrows(VaultException.class, () ->
                openBaoTemplate.write("transit-" + other + "/keys/signer-intruder", Map.of("type", "rsa-2048")));
        assertThrows(VaultException.class, () ->
                openBaoTemplate.write("pki-" + other + "/revoke", Map.of("serial_number", "00")));
        assertThrows(VaultException.class, () ->
                openBaoTemplate.write("transit-" + other + "/encrypt/webhook-secrets", Map.of("plaintext", "AA==")));
    }
}
