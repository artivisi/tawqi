package id.artivisi.tawqi.api;

import id.artivisi.tawqi.api.AdminApiDtos.AppointmentCheckResponse;
import id.artivisi.tawqi.api.AdminApiDtos.AppointmentRequest;
import id.artivisi.tawqi.api.AdminApiDtos.CheckOutcome;
import id.artivisi.tawqi.api.AdminApiDtos.HolderInfo;
import id.artivisi.tawqi.api.AdminApiDtos.HolderStatus;
import id.artivisi.tawqi.api.AdminApiDtos.NewPositionRequest;
import id.artivisi.tawqi.api.AdminApiDtos.PositionInfo;
import id.artivisi.tawqi.config.TawqiProperties;
import id.artivisi.tawqi.domain.ApiClient;
import id.artivisi.tawqi.domain.DocumentType;
import id.artivisi.tawqi.domain.PositionHolder;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.domain.SignerType;
import id.artivisi.tawqi.repository.ApiClientRepository;
import id.artivisi.tawqi.repository.DocumentTypeRepository;
import id.artivisi.tawqi.repository.PositionHolderRepository;
import id.artivisi.tawqi.repository.SignerCertificateRepository;
import id.artivisi.tawqi.repository.SignerRepository;
import id.artivisi.tawqi.service.AdminApiTokenService.AdminApiPrincipal;
import id.artivisi.tawqi.service.AdminService;
import id.artivisi.tawqi.service.AuditService;
import id.artivisi.tawqi.service.Exceptions.InvalidRequestException;
import id.artivisi.tawqi.service.Exceptions.NotFoundException;
import id.artivisi.tawqi.service.PositionService;
import id.artivisi.tawqi.service.SignerManagementLock;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The admin API: positions and appointments for a tool acting as an admin (issue #4). Every
 * change goes through {@link AdminService}, with the token's owner as actor, exactly as on the
 * admin pages; each one is also recorded against the token ({@code USED}).
 */
@Service
public class AdminApiService {

    /** One appointment: the SK fields and the SK PDF. */
    public record AppointmentInput(AppointmentRequest fields, byte[] skPdf) {
        @Override
        public boolean equals(Object o) {
            return o instanceof AppointmentInput other && fields.equals(other.fields)
                    && Arrays.equals(skPdf, other.skPdf);
        }

        @Override
        public int hashCode() {
            return 31 * fields.hashCode() + Arrays.hashCode(skPdf);
        }

        @Override
        public String toString() {
            return "AppointmentInput[" + fields + ", skPdf=" + skPdf.length + " bytes]";
        }
    }

    /** {@code created} false: this SK had already appointed the holder. */
    public record Appointed(HolderInfo holder, boolean created) {
    }

    private final PositionService positionService;
    private final AdminService adminService;
    private final SignerRepository signerRepository;
    private final PositionHolderRepository holderRepository;
    private final SignerCertificateRepository certificateRepository;
    private final ApiClientRepository apiClientRepository;
    private final DocumentTypeRepository documentTypeRepository;
    private final AuditService auditService;
    private final TawqiProperties properties;

    public AdminApiService(PositionService positionService, AdminService adminService,
                           SignerRepository signerRepository,
                           PositionHolderRepository holderRepository,
                           SignerCertificateRepository certificateRepository, ApiClientRepository apiClientRepository,
                           DocumentTypeRepository documentTypeRepository, AuditService auditService,
                           TawqiProperties properties) {
        this.positionService = positionService;
        this.adminService = adminService;
        this.signerRepository = signerRepository;
        this.holderRepository = holderRepository;
        this.certificateRepository = certificateRepository;
        this.apiClientRepository = apiClientRepository;
        this.documentTypeRepository = documentTypeRepository;
        this.auditService = auditService;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public List<PositionInfo> positions() {
        List<ApiClient> clients = apiClientRepository.findAllByOrderByNameAsc();
        return signerRepository.findByTypeOrderByUsernameAsc(SignerType.PERSONAL).stream()
                .map(p -> positionInfo(p, clients))
                .toList();
    }

    @Transactional
    public PositionInfo createPosition(AdminApiPrincipal admin, NewPositionRequest r, String ipAddress) {
        for (int i = 0; i < r.documentTypes().size(); i++) {
            String code = r.documentTypes().get(i);
            if (documentTypeRepository.findById(code).isEmpty()) {
                throw new InvalidRequestException("documentTypes[" + i + "]", "unknown document type " + code);
            }
        }
        for (int i = 0; i < r.applications().size(); i++) {
            String name = r.applications().get(i);
            if (apiClientRepository.findByName(name).filter(c -> !c.isRevoked()).isEmpty()) {
                throw new InvalidRequestException("applications[" + i + "]", "unknown or revoked application " + name);
            }
        }
        Signer position = adminService.createPosition(new PositionService.NewPosition(r.code(), r.title(),
                new LinkedHashSet<>(r.documentTypes()), new LinkedHashSet<>(r.applications())), admin.email(),
                ipAddress);
        used(admin, "POSITION_CREATED", "Signer", position.getId(), ipAddress);
        return positionInfo(position, apiClientRepository.findAllByOrderByNameAsc());
    }

    @Transactional(readOnly = true)
    public AppointmentCheckResponse check(AppointmentInput in) {
        Signer position = position(in.fields().position());
        Optional<PositionHolder> existing = positionService.holderFromSk(position.getId(), in.skPdf());
        if (existing.isPresent()) {
            PositionHolder h = existing.get();
            return new AppointmentCheckResponse(CheckOutcome.ALREADY_APPOINTED, position.getUsername(),
                    position.getPosition(), h.getPortalAccount().getEmail(), true, holderInfo(h));
        }
        PositionService.AppointmentCheck c = positionService.checkOnly(appointment(position, in));
        return new AppointmentCheckResponse(CheckOutcome.APPOINT, c.position(), c.positionTitle(), c.email(),
                c.accountExists(), null);
    }

    @Transactional
    public Appointed appoint(AdminApiPrincipal admin, AppointmentInput in, String ipAddress) {
        Signer position = position(in.fields().position());
        Optional<PositionHolder> existing = positionService.holderFromSk(position.getId(), in.skPdf());
        if (existing.isPresent()) {
            return new Appointed(holderInfo(existing.get()), false);
        }
        PositionHolder holder = adminService.appoint(appointment(position, in), admin.email(), ipAddress);
        used(admin, "APPOINTED", "PositionHolder", holder.getId(), ipAddress);
        return new Appointed(holderInfo(holder), true);
    }

    @Transactional(readOnly = true)
    public HolderInfo holder(UUID id) {
        return holderInfo(holderRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Holder not found: " + id)));
    }

    @Transactional
    public HolderInfo correctIdentifiers(AdminApiPrincipal admin, UUID holderId, AdminApiDtos.IdentifiersRequest r,
                                         String ipAddress) {
        adminService.correctHolderIdentifiers(holderId, r.nip(), Optional.ofNullable(r.nidn()), r.reason(),
                admin.email(), ipAddress);
        used(admin, "IDENTIFIERS_CORRECTED", "PositionHolder", holderId, ipAddress);
        return holder(holderId);
    }

    /**
     * Ends the appointment before its term is over, as on the admin pages: the certificate is
     * revoked and documents waiting for the holder are rejected with {@code HOLDER_ENDED}.
     */
    @Transactional
    public HolderInfo endHolder(AdminApiPrincipal admin, UUID holderId, AdminApiDtos.EndRequest r, String ipAddress) {
        adminService.endHolder(holderId, r.reason(), admin.email(), ipAddress);
        used(admin, "HOLDER_ENDED", "PositionHolder", holderId, ipAddress);
        return holder(holderId);
    }

    /** Admin-page changes of holders since {@code since}, oldest first, for reconciliation. */
    @Transactional(readOnly = true)
    public List<AdminApiDtos.ManualOverride> manualOverrides(java.time.Instant since) {
        return auditService.entriesSince(SignerManagementLock.ACTION, since).stream()
                .map(e -> new AdminApiDtos.ManualOverride(e.getCreatedAt(), e.getActor(),
                        String.valueOf(e.getDetails().get("change")), e.getEntityType(), e.getEntityId(),
                        String.valueOf(e.getDetails().get("reason"))))
                .toList();
    }

    private Signer position(String code) {
        return signerRepository.findByUsernameAndDeletedAtIsNull(code)
                .filter(s -> s.getType() == SignerType.PERSONAL)
                .orElseThrow(() -> new InvalidRequestException("position", "unknown position code " + code));
    }

    private static PositionService.Appointment appointment(Signer position, AppointmentInput in) {
        AppointmentRequest f = in.fields();
        return new PositionService.Appointment(position.getId(), f.email(), f.displayName(), f.nip(),
                Optional.ofNullable(f.nidn()), f.skNumber(), f.skDate(), f.termStart(), f.termEnd(), in.skPdf(),
                f.emailNamedInSk(), f.acting());
    }

    private void used(AdminApiPrincipal admin, String action, String entityType, UUID entityId, String ipAddress) {
        auditService.log(admin.entityType(), admin.credentialId(), "USED", admin.email(), Map.of(
                "action", action, "entityType", entityType, "entityId", entityId.toString(), "channel", "api"),
                ipAddress);
    }

    private PositionInfo positionInfo(Signer p, List<ApiClient> clients) {
        return new PositionInfo(p.getUsername(), p.getPosition(),
                p.getAllowedDocumentTypes().stream().map(DocumentType::getCode).sorted().toList(),
                clients.stream().filter(c -> !c.isRevoked() && c.mayUseSigner(p.getId())).map(ApiClient::getName)
                        .toList(),
                p.isEnded(),
                holderRepository.findBySignerOrderByTermStartDesc(p).stream()
                        .sorted(Comparator.comparing(PositionHolder::getTermStart))
                        .map(this::holderInfo).toList());
    }

    private HolderInfo holderInfo(PositionHolder h) {
        LocalDate today = LocalDate.now(properties.institution().timeZone());
        HolderStatus status = h.isEnded() || h.getTermEnd().isBefore(today) ? HolderStatus.ENDED
                : certificateRepository.findByHolderAndActiveTrue(h).isPresent() ? HolderStatus.ACTIVE
                : HolderStatus.PENDING_ACTIVATION;
        return new HolderInfo(h.getId(), h.getSigner().getUsername(), h.getPortalAccount().getEmail(),
                h.getDisplayName(), h.getNip(), h.getNidn().orElse(null), h.getAppointmentSkNumber(),
                h.getAppointmentSkDate(), h.getAppointmentSkSha256(), h.getTermStart(), h.getTermEnd(), h.isActing(), status);
    }
}
