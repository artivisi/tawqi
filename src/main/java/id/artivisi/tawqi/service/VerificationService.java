package id.artivisi.tawqi.service;

import id.artivisi.tawqi.domain.Document;
import id.artivisi.tawqi.repository.DocumentRepository;
import id.artivisi.tawqi.service.VerificationResult.SignatureCheck;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.PDSignature;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cms.CMSException;
import org.bouncycastle.cms.CMSProcessableByteArray;
import org.bouncycastle.cms.CMSSignedData;
import org.bouncycastle.cms.SignerInformation;
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoVerifierBuilder;
import org.bouncycastle.operator.OperatorCreationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class VerificationService {

    private static final Logger log = LoggerFactory.getLogger(VerificationService.class);

    private final DocumentRepository documentRepository;
    private final StorageService storageService;
    private final OpenBaoPkiService openBaoPkiService;

    public VerificationService(DocumentRepository documentRepository, StorageService storageService,
                               OpenBaoPkiService openBaoPkiService) {
        this.documentRepository = documentRepository;
        this.storageService = storageService;
        this.openBaoPkiService = openBaoPkiService;
    }

    /** Public lookup by the random verification token; never by the sequential document code. */
    public VerificationResult verifyByToken(String verificationToken) {
        Document doc = documentRepository.findByVerificationTokenAndDeletedAtIsNull(verificationToken)
                .orElseThrow(() -> new Exceptions.NotFoundException("Unknown verification token"));
        if (doc.getSignedStoragePath() == null) {
            return VerificationResult.invalid(VerificationResult.Problem.NO_SIGNATURE);
        }
        return verifyPdf(storageService.read(doc.getSignedStoragePath()));
    }

    public VerificationResult verifyPdf(byte[] pdf) {
        X509Certificate issuingCa = PdfSignerService.parseCertificatePem(openBaoPkiService.getCaCertificatePem());
        try (PDDocument document = Loader.loadPDF(pdf)) {
            List<PDSignature> signatures = document.getSignatureDictionaries();
            if (signatures.isEmpty()) {
                return VerificationResult.invalid(VerificationResult.Problem.NO_SIGNATURE);
            }
            List<SignatureCheck> checks = new ArrayList<>();
            for (PDSignature sig : signatures) {
                checks.add(check(sig, pdf, issuingCa));
            }
            VerificationResult.Problem problem;
            if (checks.stream().anyMatch(c -> !c.signatureValid())) {
                problem = VerificationResult.Problem.INVALID_SIGNATURE;
            } else if (!checks.getLast().coversWholeFile()) {
                problem = VerificationResult.Problem.MODIFIED_AFTER_SIGNING;
            } else if (checks.stream().anyMatch(c -> !c.issuedByInstallationCa())) {
                problem = VerificationResult.Problem.FOREIGN_SIGNER;
            } else {
                problem = null;
            }
            return new VerificationResult(problem == null, List.copyOf(checks), problem);
        } catch (IOException e) {
            log.info("Uploaded file is not a readable PDF: {}", e.getMessage());
            return VerificationResult.invalid(VerificationResult.Problem.NOT_A_PDF);
        }
    }

    private SignatureCheck check(PDSignature sig, byte[] pdf, X509Certificate issuingCa) throws IOException {
        int[] range = sig.getByteRange();
        boolean coversWholeFile = range.length == 4 && range[0] == 0 && range[2] + range[3] == pdf.length;
        Instant signedAt = sig.getSignDate() == null ? null : sig.getSignDate().toInstant();
        byte[] signedContent;
        byte[] contents;
        try {
            signedContent = sig.getSignedContent(pdf);
            contents = sig.getContents(pdf);
        } catch (IOException e) {
            // A readable PDF whose signature points at bytes that are not one: the file was
            // rewritten after signing (e.g. saved by macOS Preview), so the byte range no longer
            // holds the signature. A broken signature, not an unreadable file.
            log.info("Signature bytes unreadable at its byte range: {}", e.getMessage());
            return new SignatureCheck(null, null, signedAt, false, false, coversWholeFile);
        }
        try {
            CMSSignedData cms = new CMSSignedData(new CMSProcessableByteArray(signedContent), contents);
            SignerInformation signerInfo = cms.getSignerInfos().getSigners().iterator().next();
            @SuppressWarnings("unchecked")
            Collection<X509CertificateHolder> matches = cms.getCertificates().getMatches(signerInfo.getSID());
            if (matches.isEmpty()) {
                return new SignatureCheck(null, null, signedAt, false, false, coversWholeFile);
            }
            X509Certificate cert = new JcaX509CertificateConverter().setProvider("BC")
                    .getCertificate(matches.iterator().next());
            boolean signatureValid = signerInfo.verify(
                    new JcaSimpleSignerInfoVerifierBuilder().setProvider("BC").build(cert));
            return new SignatureCheck(cert.getSubjectX500Principal().getName(),
                    cert.getSerialNumber().toString(16), signedAt, signatureValid,
                    issuedBy(cert, issuingCa), coversWholeFile);
        } catch (CMSException | OperatorCreationException | GeneralSecurityException e) {
            log.info("Signature could not be verified: {}", e.getMessage());
            return new SignatureCheck(null, null, signedAt, false, false, coversWholeFile);
        }
    }

    private static boolean issuedBy(X509Certificate cert, X509Certificate ca) {
        try {
            cert.verify(ca.getPublicKey());
            return cert.getIssuerX500Principal().equals(ca.getSubjectX500Principal());
        } catch (GeneralSecurityException e) {
            return false;
        }
    }
}
