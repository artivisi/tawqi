package id.artivisi.tawqi.api;

import id.artivisi.tawqi.api.AdminApiDtos.AppointmentCheckResponse;
import id.artivisi.tawqi.api.AdminApiDtos.AppointmentRequest;
import id.artivisi.tawqi.api.AdminApiDtos.HolderInfo;
import id.artivisi.tawqi.api.AdminApiDtos.IdentifiersRequest;
import id.artivisi.tawqi.api.AdminApiDtos.NewPositionRequest;
import id.artivisi.tawqi.api.AdminApiDtos.PositionInfo;
import id.artivisi.tawqi.service.AdminApiTokenService.AdminApiPrincipal;
import id.artivisi.tawqi.service.Exceptions.InvalidRequestException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Admin API, authenticated by a personal admin token ({@code Authorization: Bearer tqa_...}).
 * Positions and appointments only; activation stays with the official.
 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminApiController {

    private final AdminApiService service;

    public AdminApiController(AdminApiService service) {
        this.service = service;
    }

    @GetMapping("/positions")
    public List<PositionInfo> positions() {
        return service.positions();
    }

    @PostMapping("/positions")
    public ResponseEntity<PositionInfo> createPosition(@AuthenticationPrincipal AdminApiPrincipal admin,
                                                       @RequestBody @Valid NewPositionRequest body,
                                                       HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.createPosition(admin, body, request.getRemoteAddr()));
    }

    /** Every check of an appointment, without writing anything. */
    @PostMapping(path = "/appointments/check", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public AppointmentCheckResponse check(@RequestPart("metadata") @Valid AppointmentRequest metadata,
                                          @RequestPart("skFile") MultipartFile skFile) {
        return service.check(new AdminApiService.AppointmentInput(metadata, bytes(skFile)));
    }

    /** 201 when appointed (invitation email queued); 200 when this SK already appointed the holder. */
    @PostMapping(path = "/appointments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<HolderInfo> appoint(@AuthenticationPrincipal AdminApiPrincipal admin,
                                              @RequestPart("metadata") @Valid AppointmentRequest metadata,
                                              @RequestPart("skFile") MultipartFile skFile,
                                              HttpServletRequest request) {
        var result = service.appoint(admin, new AdminApiService.AppointmentInput(metadata, bytes(skFile)),
                request.getRemoteAddr());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .location(URI.create("/api/v1/admin/holders/" + result.holder().id()))
                .body(result.holder());
    }

    /** Holder changes made on the admin pages (emergency path) since the given instant, oldest first. */
    @GetMapping("/manual-overrides")
    public List<AdminApiDtos.ManualOverride> manualOverrides(
            @RequestParam("since") @org.springframework.format.annotation.DateTimeFormat(
                    iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME) java.time.Instant since) {
        return service.manualOverrides(since);
    }

    @GetMapping("/holders/{id}")
    public HolderInfo holder(@PathVariable UUID id) {
        return service.holder(id);
    }

    /** NIP/NIDN correction; nothing in the certificate changes, no new activation. */
    @PostMapping("/holders/{id}/identifiers")
    public HolderInfo correctIdentifiers(@AuthenticationPrincipal AdminApiPrincipal admin, @PathVariable UUID id,
                                         @RequestBody @Valid IdentifiersRequest body, HttpServletRequest request) {
        return service.correctIdentifiers(admin, id, body, request.getRemoteAddr());
    }

    /** Ends the appointment early; documents waiting for the holder are rejected (HOLDER_ENDED). */
    @PostMapping("/holders/{id}/end")
    public HolderInfo endHolder(@AuthenticationPrincipal AdminApiPrincipal admin, @PathVariable UUID id,
                                @RequestBody @Valid AdminApiDtos.EndRequest body, HttpServletRequest request) {
        return service.endHolder(admin, id, body, request.getRemoteAddr());
    }

    private static byte[] bytes(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new InvalidRequestException("skFile", "could not be read: " + e.getMessage());
        }
    }
}
