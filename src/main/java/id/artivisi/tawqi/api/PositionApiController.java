package id.artivisi.tawqi.api;

import id.artivisi.tawqi.api.ApiDtos.Holder;
import id.artivisi.tawqi.api.ApiDtos.PositionResponse;
import id.artivisi.tawqi.config.ApiKeyAuthenticationFilter.ApiClientPrincipal;
import id.artivisi.tawqi.config.TawqiProperties;
import id.artivisi.tawqi.domain.ApiClient;
import id.artivisi.tawqi.domain.PositionHolder;
import id.artivisi.tawqi.domain.Signer;
import id.artivisi.tawqi.domain.SignerType;
import id.artivisi.tawqi.repository.ApiClientRepository;
import id.artivisi.tawqi.repository.PositionHolderRepository;
import id.artivisi.tawqi.repository.SignerCertificateRepository;
import id.artivisi.tawqi.repository.SignerRepository;
import id.artivisi.tawqi.service.Exceptions.ConflictException;
import id.artivisi.tawqi.service.Exceptions.NotFoundException;
import id.artivisi.tawqi.service.Exceptions.NotPermittedException;
import java.time.LocalDate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET /api/v1/positions/{code}: the holder in term today of a position the client may address,
 * so the application prints the same name and NIP/NIDN that Tawqi's signature shows. A
 * position the client is not granted is 404; no holder in term today is 409, the same
 * condition that refuses a submission.
 */
@RestController
@RequestMapping("/api/v1/positions")
public class PositionApiController {

    private final ApiClientRepository apiClientRepository;
    private final SignerRepository signerRepository;
    private final PositionHolderRepository holderRepository;
    private final SignerCertificateRepository certificateRepository;
    private final TawqiProperties properties;

    public PositionApiController(ApiClientRepository apiClientRepository, SignerRepository signerRepository,
                                 PositionHolderRepository holderRepository,
                                 SignerCertificateRepository certificateRepository, TawqiProperties properties) {
        this.apiClientRepository = apiClientRepository;
        this.signerRepository = signerRepository;
        this.holderRepository = holderRepository;
        this.certificateRepository = certificateRepository;
        this.properties = properties;
    }

    @GetMapping("/{code}")
    @Transactional(readOnly = true)
    public PositionResponse get(@AuthenticationPrincipal ApiClientPrincipal principal, @PathVariable String code) {
        ApiClient client = apiClientRepository.findById(principal.id())
                .filter(c -> !c.isRevoked())
                .orElseThrow(() -> new NotPermittedException("API client " + principal.name() + " is revoked"));
        Signer position = signerRepository.findByUsernameAndDeletedAtIsNull(code)
                .filter(s -> s.getType() == SignerType.PERSONAL && client.mayUseSigner(s.getId()))
                .orElseThrow(() -> new NotFoundException("Position not found: " + code));
        LocalDate today = LocalDate.now(properties.institution().timeZone());
        PositionHolder h = holderRepository.findCurrent(position, today)
                .orElseThrow(() -> new ConflictException("Position " + code + " (" + position.getPosition()
                        + ") has no holder in term on " + today));
        return new PositionResponse(position.getUsername(), position.getPosition(),
                new Holder(h.getDisplayName(), h.getNip(), h.getNidn().orElse(null), h.getTermStart(),
                        h.getTermEnd(), certificateRepository.findByHolderAndActiveTrue(h).isPresent()));
    }
}
