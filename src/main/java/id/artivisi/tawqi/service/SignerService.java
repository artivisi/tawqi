package id.artivisi.tawqi.service;

import id.artivisi.tawqi.config.TawqiProperties;
import id.artivisi.tawqi.domain.DocumentType;
import id.artivisi.tawqi.domain.PositionHolder;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.domain.SignerCertificate;
import id.artivisi.tawqi.domain.SignerType;
import id.artivisi.tawqi.repository.DocumentTypeRepository;
import id.artivisi.tawqi.repository.SignerCertificateRepository;
import id.artivisi.tawqi.repository.SignerRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.LinkedHashMap;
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

    /** Creates an institutional key's Transit key and issues its certificate, valid one year (§3.1). */
    @Transactional
    public SignerCertificate issueInstitutionalCertificate(Signer signer, String actor) {
        if (signer.getType() != SignerType.INSTITUTIONAL) {
            throw new IllegalArgumentException(signer.getUsername() + " is not an institutional key");
        }
        certificateRepository.findBySignerAndHolderIsNullAndActiveTrue(signer).ifPresent(c -> {
            throw new IllegalStateException("Signer " + signer.getUsername() + " already has an active certificate");
        });
        X500NameBuilder b = new X500NameBuilder(BCStyle.INSTANCE);
        b.addRDN(BCStyle.CN, signer.getDisplayName());
        b.addRDN(BCStyle.OU, signer.getUnitName());
        b.addRDN(BCStyle.O, properties.institution().name());
        return issue(signer, null, signer.getId().toString(), b.build(), Instant.now().plus(Duration.ofDays(365)),
                actor);
    }

    /**
     * Creates a position holder's Transit key and issues its certificate at activation
     * (docs/manual/02-penanda-tangan.md §2). Subject: the holder's name, the position title,
     * the institution. It expires at the end of the last day of the term in the SK
     * (institution time zone).
     */
    @Transactional
    public SignerCertificate issueHolderCertificate(PositionHolder holder, String actor) {
        certificateRepository.findByHolderAndActiveTrue(holder).ifPresent(c -> {
            throw new IllegalStateException("Holder " + holder.getId() + " of " + holder.getSigner().getUsername()
                    + " already has an active certificate");
        });
        X500NameBuilder b = new X500NameBuilder(BCStyle.INSTANCE);
        b.addRDN(BCStyle.CN, holder.getDisplayName());
        b.addRDN(BCStyle.T, holder.getPosition());
        b.addRDN(BCStyle.O, properties.institution().name());
        ZoneId zone = properties.institution().timeZone();
        Instant notAfter = holder.getTermEnd().plusDays(1).atStartOfDay(zone).toInstant().minusSeconds(1);
        return issue(holder.getSigner(), holder, holder.getId().toString(), b.build(), notAfter, actor);
    }

    private SignerCertificate issue(Signer signer, PositionHolder holder, String keySuffix, X500Name subject,
                                    Instant notAfter, String actor) {
        String keyName = openBaoPkiService.createTransitKey(keySuffix);
        CertificateInfo info = openBaoPkiService.issueCertificateForTransitKey(subject, keyName, notAfter);

        SignerCertificate cert = new SignerCertificate();
        cert.setSigner(signer);
        cert.setHolder(holder);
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
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("serial", info.serialNumber());
        details.put("transitKey", keyName);
        details.put("expiresAt", info.expiresAt().toString());
        if (holder != null) {
            details.put("holder", holder.getId().toString());
        }
        auditService.log("Signer", signer.getId(), "CERTIFICATE_ISSUED", actor, details, null);
        return saved;
    }
}
