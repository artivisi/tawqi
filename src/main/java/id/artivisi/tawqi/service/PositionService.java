package id.artivisi.tawqi.service;

import id.artivisi.tawqi.config.TawqiProperties;
import id.artivisi.tawqi.domain.ApiClient;
import id.artivisi.tawqi.domain.DocumentType;
import id.artivisi.tawqi.domain.PortalAccount;
import id.artivisi.tawqi.domain.PositionHolder;
import id.artivisi.tawqi.domain.RejectionKind;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.domain.SignerType;
import id.artivisi.tawqi.repository.ApiClientRepository;
import id.artivisi.tawqi.repository.DocumentTypeRepository;
import id.artivisi.tawqi.repository.PortalAccountRepository;
import id.artivisi.tawqi.repository.PositionHolderRepository;
import id.artivisi.tawqi.repository.SignerCertificateRepository;
import id.artivisi.tawqi.repository.SignerRepository;
import id.artivisi.tawqi.service.Exceptions.ConflictException;
import id.artivisi.tawqi.service.Exceptions.InvalidRequestException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Positions and their holders (docs/signer-types.md). A position is the stable code
 * applications address; a holder is one person in it under one appointment SK. The SK names
 * the holder's institutional email; its PDF is stored and hashed at appointment.
 */
@Service
public class PositionService {

    private static final Logger log = LoggerFactory.getLogger(PositionService.class);
    private static final Pattern CODE = Pattern.compile("^[a-z0-9][a-z0-9.-]*$");
    private static final Pattern NIDN = Pattern.compile("^[0-9]{10}$");
    private static final byte[] PDF_MAGIC = "%PDF-".getBytes(StandardCharsets.US_ASCII);

    private final SignerRepository signerRepository;
    private final PositionHolderRepository holderRepository;
    private final PortalAccountRepository accountRepository;
    private final SignerCertificateRepository certificateRepository;
    private final ApiClientRepository apiClientRepository;
    private final DocumentTypeRepository documentTypeRepository;
    private final SignerService signerService;
    private final SigningService signingService;
    private final OpenBaoPkiService openBaoPkiService;
    private final StorageService storageService;
    private final MailService mailService;
    private final AuditService auditService;
    private final TawqiProperties properties;

    public PositionService(SignerRepository signerRepository, PositionHolderRepository holderRepository,
                           PortalAccountRepository accountRepository,
                           SignerCertificateRepository certificateRepository, ApiClientRepository apiClientRepository,
                           DocumentTypeRepository documentTypeRepository, SignerService signerService, SigningService signingService,
                           OpenBaoPkiService openBaoPkiService, StorageService storageService,
                           MailService mailService, AuditService auditService, TawqiProperties properties) {
        this.signerRepository = signerRepository;
        this.holderRepository = holderRepository;
        this.accountRepository = accountRepository;
        this.certificateRepository = certificateRepository;
        this.apiClientRepository = apiClientRepository;
        this.documentTypeRepository = documentTypeRepository;
        this.signerService = signerService;
        this.signingService = signingService;
        this.openBaoPkiService = openBaoPkiService;
        this.storageService = storageService;
        this.mailService = mailService;
        this.auditService = auditService;
        this.properties = properties;
    }

    // ---------------------------------------------------------------- positions

    /** A position: its code, title, the document types it signs, and the applications that may address it. */
    public record NewPosition(String code, String title, Set<String> documentTypes, Set<String> apiClients) {
    }

    @Transactional
    public Signer createPosition(NewPosition p, String actor, String ipAddress) {
        if (p.code() == null || !CODE.matcher(p.code()).matches()) {
            throw new InvalidRequestException("code", "lowercase letters, digits, '.' and '-', e.g. kaprodi.si");
        }
        requireText(p.title(), "title");
        if (p.documentTypes().isEmpty()) {
            throw new InvalidRequestException("documentTypes", "choose at least one");
        }
        if (signerRepository.existsByUsername(p.code())) {
            throw new ConflictException("Code " + p.code() + " is already used; codes are never reused");
        }
        Signer position = signerService.create(Signer.personal(p.code(), p.title().trim(), actor), p.documentTypes(),
                actor);
        for (String clientName : p.apiClients()) {
            ApiClient client = apiClientRepository.findByName(clientName)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown API client: " + clientName));
            client.getSigners().add(position);
            auditService.log("ApiClient", client.getId(), "SIGNER_GRANTED", actor,
                    Map.of("signer", position.getUsername()), ipAddress);
        }
        log.info("Position {} ({}) created by {}", LogText.clean(position.getUsername()),
                LogText.clean(position.getPosition()), LogText.clean(actor));
        return position;
    }

    /** What {@link #grantAccess} changed: entries added, and entries that were already granted. */
    public record GrantResult(int typesAdded, int clientsAdded, int unchanged) {
    }

    /**
     * Adds document types to an existing position and lets API clients address it. Only adds:
     * nothing is removed, and what is already granted counts as unchanged. An unknown or ended
     * position, document type or client is an error.
     */
    @Transactional
    public GrantResult grantAccess(String code, Set<String> documentTypes, Set<String> apiClients, String actor,
                                   String ipAddress) {
        Signer position = signerRepository.findByUsernameAndDeletedAtIsNull(code)
                .filter(x -> x.getType() == SignerType.PERSONAL)
                .orElseThrow(() -> new IllegalArgumentException("Unknown position: " + code));
        if (position.isEnded()) {
            throw new ConflictException("Position " + code + " has ended");
        }
        int typesAdded = 0;
        int clientsAdded = 0;
        int unchanged = 0;
        Set<String> added = new TreeSet<>();
        for (String typeCode : documentTypes) {
            DocumentType type = documentTypeRepository.findById(typeCode)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown document type: " + typeCode));
            if (position.getAllowedDocumentTypes().add(type)) {
                added.add(typeCode);
                typesAdded++;
            } else {
                unchanged++;
            }
        }
        if (!added.isEmpty()) {
            position.setUpdatedBy(actor);
            auditService.log("Signer", position.getId(), "DOCUMENT_TYPES_ADDED", actor, Map.of("added", added),
                    ipAddress);
        }
        for (String clientName : apiClients) {
            ApiClient client = apiClientRepository.findByName(clientName)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown API client: " + clientName));
            if (client.getSigners().add(position)) {
                auditService.log("ApiClient", client.getId(), "SIGNER_GRANTED", actor,
                        Map.of("signer", position.getUsername()), ipAddress);
                clientsAdded++;
            } else {
                unchanged++;
            }
        }
        log.info("Position {} access: {} types added, {} clients added, {} unchanged by {}",
                LogText.clean(code), typesAdded, clientsAdded, unchanged, LogText.clean(actor));
        return new GrantResult(typesAdded, clientsAdded, unchanged);
    }

    // ---------------------------------------------------------------- holders

    /**
     * Appointment of one person to a position, from the SK. {@code emailNamedInSk}: the admin
     * confirms the SK names {@code email} as the appointee's institutional address.
     */
    public record Appointment(UUID positionId, String email, String displayName, String nip, Optional<String> nidn,
                              String skNumber, LocalDate skDate,
                              LocalDate termStart, LocalDate termEnd, byte[] skPdf, boolean emailNamedInSk,
                              boolean acting) {
        /** Compares the skPdf array by content; toString prints its length, not the bytes. */
        @Override
        public boolean equals(Object o) {
            return o instanceof Appointment other
                    && Objects.equals(positionId, other.positionId)
                    && Objects.equals(email, other.email)
                    && Objects.equals(displayName, other.displayName)
                    && Objects.equals(nip, other.nip)
                    && Objects.equals(nidn, other.nidn)
                    && Objects.equals(skNumber, other.skNumber)
                    && Objects.equals(skDate, other.skDate)
                    && Objects.equals(termStart, other.termStart)
                    && Objects.equals(termEnd, other.termEnd)
                    && Arrays.equals(skPdf, other.skPdf)
                    && emailNamedInSk == other.emailNamedInSk;
        }

        @Override
        public int hashCode() {
            return 31 * Objects.hash(positionId, email, displayName, nip, nidn, skNumber, skDate, termStart, termEnd,
                    emailNamedInSk) + Arrays.hashCode(skPdf);
        }

        @Override
        public String toString() {
            return "Appointment["
                    + "positionId=" + positionId
                    + ", email=" + email
                    + ", displayName=" + displayName
                    + ", nip=" + nip
                    + ", nidn=" + nidn
                    + ", skNumber=" + skNumber
                    + ", skDate=" + skDate
                    + ", termStart=" + termStart
                    + ", termEnd=" + termEnd
                    + ", skPdf=" + (skPdf == null ? "null" : skPdf.length + " bytes")
                    + ", emailNamedInSk=" + emailNamedInSk
                    + "]";
        }
    }

    /**
     * Appoints a holder. The person's account is created on their first appointment and
     * reused later (same email). The term may not overlap another holder of the position that
     * has not ended. Stores the SK PDF and queues the activation invitation.
     */
    @Transactional
    public PositionHolder appoint(Appointment a, String actor, String ipAddress) {
        Signer position = checkAppointment(a);
        String email = PortalAccount.normalizeEmail(a.email());

        String sha256 = Commands.sha256Hex(a.skPdf());
        String path = storageService.storeAppointmentSk(sha256, a.skPdf());
        PortalAccount account = accountRepository.findByEmail(email)
                .orElseGet(() -> accountRepository.save(PortalAccount.create(email, actor)));
        PositionHolder holder = holderRepository.save(PositionHolder.appoint(position, account, a.displayName().trim(),
                a.nip().trim(), a.nidn().orElse(null), a.skNumber().trim(), a.skDate(), sha256, path, a.termStart(),
                a.termEnd(), a.acting(), actor));
        account.getHoldings().add(holder);
        position.getHolders().add(holder);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("position", position.getUsername());
        details.put("email", email);
        details.put("displayName", holder.getDisplayName());
        details.put("nip", holder.getNip());
        holder.getNidn().ifPresent(n -> details.put("nidn", n));
        details.put("skNumber", holder.getAppointmentSkNumber());
        details.put("skDate", holder.getAppointmentSkDate().toString());
        details.put("skSha256", sha256);
        details.put("emailNamedInSk", true);
        details.put("acting", holder.isActing());
        details.put("termStart", holder.getTermStart().toString());
        details.put("termEnd", holder.getTermEnd().toString());
        auditService.log("PositionHolder", holder.getId(), "APPOINTED", actor, details, ipAddress);
        mailService.enqueueActivationInvite(holder, actor);
        log.info("{} appointed to {} ({} to {}) by {}", LogText.clean(email), LogText.clean(position.getUsername()),
                a.termStart(), a.termEnd(), LogText.clean(actor));
        return holder;
    }

    /** What {@link #appoint} would do with {@code a}; refuses exactly as {@code appoint} does. Writes nothing. */
    public record AppointmentCheck(String position, String positionTitle, String email, boolean accountExists) {
    }

    @Transactional(readOnly = true)
    public AppointmentCheck checkOnly(Appointment a) {
        Signer position = checkAppointment(a);
        String email = PortalAccount.normalizeEmail(a.email());
        return new AppointmentCheck(position.getUsername(), position.getPosition(), email,
                accountRepository.findByEmail(email).isPresent());
    }

    /** The open holder of {@code positionId} appointed from an SK with this content, if any. */
    @Transactional(readOnly = true)
    public Optional<PositionHolder> holderFromSk(UUID positionId, byte[] skPdf) {
        String sha256 = Commands.sha256Hex(skPdf);
        return signerRepository.findById(positionId).stream()
                .flatMap(p -> holderRepository.findBySignerOrderByTermStartDesc(p).stream())
                .filter(h -> !h.isEnded() && MessageDigest.isEqual(
                        h.getAppointmentSkSha256().getBytes(StandardCharsets.US_ASCII),
                        sha256.getBytes(StandardCharsets.US_ASCII)))
                .findFirst();
    }

    private Signer checkAppointment(Appointment a) {
        Signer position = signerRepository.findById(a.positionId())
                .orElseThrow(() -> new Exceptions.NotFoundException("Position not found: " + a.positionId()));
        if (position.getType() != SignerType.PERSONAL) {
            throw new InvalidRequestException("position", position.getUsername() + " is an institutional key");
        }
        if (position.isEnded()) {
            throw new ConflictException("Position " + position.getUsername() + " has ended");
        }
        requireText(a.displayName(), "displayName");
        requireText(a.nip(), "nip");
        Objects.requireNonNull(a.nidn(), "nidn must be an Optional");
        a.nidn().ifPresent(n -> {
            if (!NIDN.matcher(n).matches()) {
                throw new InvalidRequestException("nidn", "10 digits");
            }
        });
        requireText(a.skNumber(), "skNumber");
        if (a.skDate() == null) {
            throw new InvalidRequestException("skDate", "required");
        }
        if (a.termStart() == null || a.termEnd() == null) {
            throw new InvalidRequestException("term", "start and end are required");
        }
        if (!a.termEnd().isAfter(a.termStart())) {
            throw new InvalidRequestException("term", "end must be after start");
        }
        if (a.termEnd().isBefore(LocalDate.now(properties.institution().timeZone()))) {
            throw new InvalidRequestException("termEnd", "is in the past");
        }
        if (a.skPdf() == null || a.skPdf().length == 0) {
            throw new InvalidRequestException("skFile", "upload the SK as PDF");
        }
        if (a.skPdf().length < PDF_MAGIC.length
                || !Arrays.equals(Arrays.copyOf(a.skPdf(), PDF_MAGIC.length), PDF_MAGIC)) {
            throw new InvalidRequestException("skFile", "is not a PDF");
        }
        if (!a.emailNamedInSk()) {
            throw new InvalidRequestException("emailNamedInSk", "confirm that the SK names this email");
        }
        String email = PortalAccount.normalizeEmail(a.email());
        requireAllowedDomain(email);
        for (PositionHolder other : holderRepository.findBySignerOrderByTermStartDesc(position)) {
            if (!other.isEnded() && other.isActing() == a.acting() && !a.termStart().isAfter(other.getTermEnd())
                    && !a.termEnd().isBefore(other.getTermStart())) {
                throw new ConflictException("Term " + a.termStart() + " to " + a.termEnd() + " overlaps "
                        + other.getDisplayName() + " (" + other.getTermStart() + " to " + other.getTermEnd()
                        + "); end that holder first");
            }
        }
        return position;
    }

    /**
     * Corrects a holder's NIP and NIDN (typing error in the appointment). Neither is in the
     * certificate or the signed PDF: nothing is reissued and waiting documents are untouched.
     */
    @Transactional
    public PositionHolder correctIdentifiers(UUID holderId, String nip, Optional<String> nidn, String reason,
                                             String actor, String ipAddress) {
        PositionHolder holder = openHolder(holderId);
        requireText(nip, "nip");
        Objects.requireNonNull(nidn, "nidn must be an Optional");
        nidn.ifPresent(n -> {
            if (!NIDN.matcher(n).matches()) {
                throw new InvalidRequestException("nidn", "10 digits");
            }
        });
        requireText(reason, "reason");
        String newNip = nip.trim();
        if (newNip.equals(holder.getNip()) && nidn.equals(holder.getNidn())) {
            throw new InvalidRequestException("nip", "NIP and NIDN are unchanged");
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("position", holder.getSigner().getUsername());
        details.put("oldNip", holder.getNip());
        details.put("newNip", newNip);
        details.put("oldNidn", holder.getNidn().orElse(""));
        details.put("newNidn", nidn.orElse(""));
        details.put("reason", reason.trim());
        holder.correctIdentifiers(newNip, nidn.orElse(null), actor);
        auditService.log("PositionHolder", holderId, "IDENTIFIERS_CORRECTED", actor, details, ipAddress);
        log.info("NIP/NIDN of holder {} of {} corrected by {}", LogText.clean(holderId),
                LogText.clean(holder.getSigner().getUsername()), LogText.clean(actor));
        return holder;
    }

    /**
     * Renames a holder (degree conferred, name corrected). The name is the certificate CN, so
     * the active certificate is revoked as superseded and the holder activates again for a new
     * key and certificate. The holding continues: documents waiting for it stay pending and are
     * signed after the new activation. Documents signed before keep the name they were signed
     * under.
     */
    @Transactional
    public PositionHolder renameHolder(UUID holderId, String displayName, String reason, String actor,
                                       String ipAddress) {
        PositionHolder holder = openHolder(holderId);
        requireText(displayName, "displayName");
        requireText(reason, "reason");
        String newName = displayName.trim();
        if (newName.equals(holder.getDisplayName())) {
            throw new InvalidRequestException("displayName", "the name is unchanged");
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("position", holder.getSigner().getUsername());
        details.put("oldDisplayName", holder.getDisplayName());
        details.put("newDisplayName", newName);
        details.put("reason", reason.trim());
        holder.rename(newName, actor);
        supersedeCertificate(holder, "Nama diubah: " + reason.trim(), actor, details);
        auditService.log("PositionHolder", holderId, "RENAMED", actor, details, ipAddress);
        log.info("Holder {} of {} renamed by {}", holderId, LogText.clean(holder.getSigner().getUsername()),
                LogText.clean(actor));
        return holder;
    }

    /**
     * Renames a position whose duties stay the same (reorganisation, statute change). The code,
     * grants, holders and waiting documents are unchanged. The title is the certificate T, so
     * each holder's active certificate is revoked as superseded and the holder activates again.
     * Documents signed before keep the title they were signed under.
     */
    @Transactional
    public Signer renamePosition(UUID positionId, String title, String reason, String actor, String ipAddress) {
        Signer position = signerRepository.findById(positionId)
                .orElseThrow(() -> new Exceptions.NotFoundException("Position not found: " + positionId));
        if (position.getType() != SignerType.PERSONAL) {
            throw new InvalidRequestException("position", position.getUsername() + " is an institutional key");
        }
        if (position.isEnded()) {
            throw new ConflictException("Position " + position.getUsername() + " has ended");
        }
        requireText(title, "title");
        requireText(reason, "reason");
        String newTitle = title.trim();
        if (newTitle.equals(position.getPosition())) {
            throw new InvalidRequestException("title", "the title is unchanged");
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("position", position.getUsername());
        details.put("oldTitle", position.getPosition());
        details.put("newTitle", newTitle);
        details.put("reason", reason.trim());
        position.retitle(newTitle, actor);
        for (PositionHolder holder : holderRepository.findBySignerOrderByTermStartDesc(position)) {
            if (!holder.isEnded()) {
                Map<String, Object> holderDetails = new LinkedHashMap<>();
                holderDetails.put("position", position.getUsername());
                holderDetails.put("newTitle", newTitle);
                supersedeCertificate(holder, "Nama jabatan diubah: " + reason.trim(), actor, holderDetails);
                if (holderDetails.containsKey("supersededCertificate")) {
                    auditService.log("PositionHolder", holder.getId(), "POSITION_RENAMED", actor, holderDetails,
                            ipAddress);
                }
            }
        }
        auditService.log("Signer", positionId, "POSITION_RENAMED", actor, details, ipAddress);
        log.info("Position {} renamed by {}", LogText.clean(position.getUsername()), LogText.clean(actor));
        return position;
    }

    /**
     * Revokes the holder's active certificate, if any, because its subject changed: not an
     * end of the holding. The holding becomes pending activation; the holder is invited again.
     */
    private void supersedeCertificate(PositionHolder holder, String reason, String actor,
                                      Map<String, Object> details) {
        certificateRepository.findByHolderAndActiveTrue(holder).ifPresent(cert -> {
            cert.revoke(reason, Instant.now(), actor);
            openBaoPkiService.revokeCertificate(cert.getCertificateSerial());
            details.put("supersededCertificate", cert.getCertificateSerial());
            mailService.enqueueReactivationInvite(holder, reason, actor);
        });
    }

    private PositionHolder openHolder(UUID holderId) {
        PositionHolder holder = holderRepository.findById(holderId)
                .orElseThrow(() -> new Exceptions.NotFoundException("Holder not found: " + holderId));
        if (holder.isEnded()) {
            throw new ConflictException(holder.getDisplayName() + " of " + holder.getSigner().getUsername()
                    + " has ended");
        }
        return holder;
    }

    /**
     * Ends a holding before or at its term end (moved, replaced, misuse): revokes its
     * certificate (CRL) and rejects the documents waiting for it, so applications resubmit to
     * the next holder. Documents signed before stay valid.
     */
    @Transactional
    public void endHolder(UUID holderId, String reason, String actor, String ipAddress) {
        requireText(reason, "reason");
        PositionHolder holder = holderRepository.findById(holderId)
                .orElseThrow(() -> new Exceptions.NotFoundException("Holder not found: " + holderId));
        if (holder.isEnded()) {
            throw new ConflictException(holder.getDisplayName() + " of " + holder.getSigner().getUsername()
                    + " has already ended");
        }
        Instant now = Instant.now();
        holder.end(reason.trim(), actor, now);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("position", holder.getSigner().getUsername());
        details.put("reason", reason.trim());
        certificateRepository.findByHolderAndActiveTrue(holder).ifPresent(cert -> {
            cert.revoke(reason.trim(), now, actor);
            openBaoPkiService.revokeCertificate(cert.getCertificateSerial());
            details.put("revokedCertificate", cert.getCertificateSerial());
        });
        details.put("rejectedDocuments", signingService.rejectWaitingFor(holder, RejectionKind.HOLDER_ENDED,
                "Jabatan berakhir: " + reason.trim(),
                actor));
        auditService.log("PositionHolder", holderId, "ENDED", actor, details, ipAddress);
        log.info("Holder {} of {} ended by {}", LogText.clean(holder.getPortalAccount().getEmail()),
                LogText.clean(holder.getSigner().getUsername()), LogText.clean(actor));
    }

    /**
     * Daily: rejects documents still waiting for a holder whose term is over, so applications
     * resubmit to the next holder. The holder is not ended; its certificate has expired.
     */
    @Transactional
    public int rejectWaitingForTermsOver() {
        LocalDate today = LocalDate.now(properties.institution().timeZone());
        int rejected = 0;
        for (PositionHolder holder : holderRepository.findByEndedAtIsNullAndTermEndBefore(today)) {
            rejected += signingService.rejectWaitingFor(holder, RejectionKind.TERM_ENDED,
                    "Masa jabatan berakhir " + holder.getTermEnd(),
                    "system");
        }
        return rejected;
    }

    void requireAllowedDomain(String email) {
        String domain = email.substring(email.lastIndexOf('@') + 1);
        if (!properties.portal().allowedEmailDomains().contains(domain)) {
            throw new InvalidRequestException("email", email + " is outside tawqi.portal.allowed-email-domains "
                    + properties.portal().allowedEmailDomains());
        }
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new InvalidRequestException(field, "required");
        }
    }
}
