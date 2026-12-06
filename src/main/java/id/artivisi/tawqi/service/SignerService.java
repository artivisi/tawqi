package id.artivisi.tawqi.service;

import id.artivisi.tawqi.config.TawqiProperties;
import id.artivisi.tawqi.domain.DocumentType;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.domain.SignerCertificate;
import id.artivisi.tawqi.repository.DocumentTypeRepository;
import id.artivisi.tawqi.repository.SignerCertificateRepository;
import id.artivisi.tawqi.repository.SignerRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.Set;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x500.X500NameBuilder;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Signer records, their document-type allow-lists, Transit keys and certificates. */
@Service
public class SignerService {

    private final SignerRepository signerRepository;
    private final SignerCertificateRepository certificateRepository;
    private final DocumentTypeRepository documentTypeRepository;
    private final OpenBaoPkiService openBaoPkiService;
    private final AuditService auditService;
    private final TawqiProperties properties;

    public SignerService(SignerRepository signerRepository, SignerCertificateRepository certificateRepository,
                         DocumentTypeRepository documentTypeRepository, OpenBaoPkiService openBaoPkiService,
                         AuditService auditService, TawqiProperties properties) {
        this.signerRepository = signerRepository;
        this.certificateRepository = certificateRepository;
        this.documentTypeRepository = documentTypeRepository;
        this.openBaoPkiService = openBaoPkiService;
        this.auditService = auditService;
        this.properties = properties;
    }

    @Transactional
    public Signer create(Signer signer, Set<String> allowedDocumentTypeCodes, String actor) {
        for (String code : allowedDocumentTypeCodes) {
            DocumentType type = documentTypeRepository.findById(code)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown document type: " + code));
            signer.getAllowedDocumentTypes().add(type);
        }
        Signer saved = signerRepository.save(signer);
        auditService.log("Signer", saved.getId(), "CREATED", actor,
                Map.of("type", saved.getType().name(), "username", saved.getUsername(),
                        "allowedDocumentTypes", allowedDocumentTypeCodes), null);
        return saved;
    }

    /**
     * Creates the signer's Transit key and issues its certificate. Personal signers: at
     * activation (docs/manual/02-penanda-tangan.md §1). Institutional: at creation (§3.1).
     */
    @Transactional
    public SignerCertificate issueCertificate(Signer signer, String actor) {
        certificateRepository.findBySignerAndActiveTrue(signer).ifPresent(c -> {
            throw new IllegalStateException("Signer " + signer.getUsername() + " already has an active certificate");
        });
        String keyName = openBaoPkiService.createTransitKey(signer.getId().toString());
        CertificateInfo info = openBaoPkiService.issueCertificateForTransitKey(subjectOf(signer), keyName,
                notAfter(signer));

        SignerCertificate cert = new SignerCertificate();
        cert.setSigner(signer);
        cert.setTransitKeyName(keyName);
        cert.setCertificateSerial(info.serialNumber());
        cert.setCertificatePem(info.certificatePem());
        cert.setIssuingCaPem(info.issuingCaPem());
        cert.setIssuedAt(Instant.now());
        cert.setExpiresAt(info.expiresAt());
        cert.setActive(true);
        cert.setCreatedBy(actor);
        cert.setUpdatedBy(actor);
        SignerCertificate saved = certificateRepository.save(cert);
        auditService.log("Signer", signer.getId(), "CERTIFICATE_ISSUED", actor,
                Map.of("serial", info.serialNumber(), "transitKey", keyName,
                        "expiresAt", info.expiresAt().toString()), null);
        return saved;
    }

    /**
     * A personal signer's certificate expires at the end of the last day of the term in the
     * appointment SK (institution time zone). An institutional key has no term: one year.
     */
    Instant notAfter(Signer signer) {
        ZoneId zone = properties.institution().timeZone();
        return switch (signer.getType()) {
            case PERSONAL -> signer.getTermEnd().plusDays(1).atStartOfDay(zone).toInstant().minusSeconds(1);
            case INSTITUTIONAL -> Instant.now().plus(Duration.ofDays(365));
        };
    }

    /** Certificate subject per docs/signer-types.md. */
    X500Name subjectOf(Signer signer) {
        X500NameBuilder b = new X500NameBuilder(BCStyle.INSTANCE);
        b.addRDN(BCStyle.CN, signer.getDisplayName());
        switch (signer.getType()) {
            case PERSONAL -> b.addRDN(BCStyle.T, signer.getPosition());
            case INSTITUTIONAL -> b.addRDN(BCStyle.OU, signer.getUnitName());
        }
        b.addRDN(BCStyle.O, properties.institution().name());
        return b.build();
    }
}
