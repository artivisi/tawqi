package id.artivisi.tawqi.api;

import id.artivisi.tawqi.api.ApiDtos.DocumentResponse;
import id.artivisi.tawqi.api.ApiDtos.RevokeRequest;
import id.artivisi.tawqi.api.ApiDtos.SignNowRequest;
import id.artivisi.tawqi.api.ApiDtos.SubmitRequest;
import id.artivisi.tawqi.config.ApiKeyAuthenticationFilter.ApiClientPrincipal;
import id.artivisi.tawqi.service.Commands;
import id.artivisi.tawqi.service.Exceptions.InvalidRequestException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.io.IOException;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Document endpoints of the integration contract (docs/developer-guide/README.md). */
@RestController
@RequestMapping("/api/v1/documents")
public class DocumentApiController {

    public static final String HEADER_DOCUMENT_ID = "X-Tawqi-Document-Id";
    public static final String HEADER_DOCUMENT_CODE = "X-Tawqi-Document-Code";
    public static final String HEADER_VERIFICATION_URL = "X-Tawqi-Verification-Url";

    private final ApiDocumentService service;

    public DocumentApiController(ApiDocumentService service) {
        this.service = service;
    }

    /** Pattern A. 201 when created, 200 when externalReference already exists with the same content. */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<DocumentResponse> submit(@AuthenticationPrincipal ApiClientPrincipal client,
                                                   @RequestPart("metadata") @Valid SubmitRequest metadata,
                                                   @RequestPart("file") MultipartFile file,
                                                   HttpServletRequest request) {
        var cmd = new Commands.Submit(metadata.externalReference(), metadata.documentType(), metadata.title(),
                metadata.subject().toCommand(), metadata.issueDate(),
                metadata.signers().stream()
                        .map(s -> new Commands.SignerAssignment(s.username(), s.signaturePlacement().toDomain(), s.acting()))
                        .toList(),
                metadata.workflow(), metadata.callbackUrl(), filename(file), bytes(file));
        var result = service.submit(client, cmd, request.getRemoteAddr());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .location(location(result.document().id()))
                .body(result.document());
    }

    /**
     * Pattern B. Body is the signed PDF; document ID, code and verification URL are in headers.
     * 201 when signed now, 200 when externalReference already exists with the same content.
     */
    @PostMapping(path = "/sign-now", consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> signNow(@AuthenticationPrincipal ApiClientPrincipal client,
                                          @RequestPart("metadata") @Valid SignNowRequest metadata,
                                          @RequestPart("file") MultipartFile file,
                                          HttpServletRequest request) {
        var cmd = new Commands.SignNow(metadata.externalReference(), metadata.documentType(), metadata.title(),
                metadata.subject().toCommand(), metadata.issueDate(), metadata.institutionalKey(),
                new Commands.RequestedBy(metadata.requestedBy().user(), metadata.requestedBy().unit()),
                metadata.signaturePlacement().toDomain(), filename(file), bytes(file));
        var result = service.signNow(client, cmd, request.getRemoteAddr());
        return pdfResponse(result.document(), result.pdf(), result.created() ? HttpStatus.CREATED : HttpStatus.OK);
    }

    @GetMapping("/{id}")
    public DocumentResponse get(@AuthenticationPrincipal ApiClientPrincipal client, @PathVariable UUID id) {
        return service.get(client, id);
    }

    @GetMapping(path = "/{id}/signed.pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> signedPdf(@AuthenticationPrincipal ApiClientPrincipal client, @PathVariable UUID id) {
        var result = service.signedPdf(client, id);
        return pdfResponse(result.document(), result.pdf(), HttpStatus.OK);
    }

    @PostMapping("/{id}/revoke")
    public DocumentResponse revoke(@AuthenticationPrincipal ApiClientPrincipal client, @PathVariable UUID id,
                                   @RequestBody @Valid RevokeRequest body, HttpServletRequest request) {
        return service.revoke(client, id, body.reason(), request.getRemoteAddr());
    }

    private static ResponseEntity<byte[]> pdfResponse(DocumentResponse doc, byte[] pdf, HttpStatus status) {
        return ResponseEntity.status(status)
                .location(location(doc.id()))
                .header(HEADER_DOCUMENT_ID, doc.id().toString())
                .header(HEADER_DOCUMENT_CODE, doc.documentCode())
                .header(HEADER_VERIFICATION_URL, doc.verificationUrl())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(doc.documentCode() + ".pdf").build().toString())
                .contentType(MediaType.APPLICATION_PDF)
                .body(pdf);
    }

    private static URI location(UUID id) {
        return URI.create("/api/v1/documents/" + id);
    }

    private static String filename(MultipartFile file) {
        String name = file.getOriginalFilename();
        if (name == null || name.isBlank()) {
            throw new InvalidRequestException("file", "filename is required");
        }
        return name;
    }

    private static byte[] bytes(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new InvalidRequestException("file", "could not be read: " + e.getMessage());
        }
    }
}
