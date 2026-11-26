package id.artivisi.tawqi.web;

import id.artivisi.tawqi.config.TawqiProperties;
import id.artivisi.tawqi.service.PublicVerificationService;
import id.artivisi.tawqi.service.PublicVerificationService.UploadCheck;
import id.artivisi.tawqi.service.OpenBaoPkiService;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

/**
 * Public verification on the verify host (docs/manual/03-verifikasi.md). Read-only, no login.
 * HostRoutingFilter keeps these paths off the sign host and everything else off this host.
 */
@Controller
public class VerifyController {

    private final PublicVerificationService service;
    private final OpenBaoPkiService openBaoPkiService;
    private final TawqiProperties properties;

    public VerifyController(PublicVerificationService service, OpenBaoPkiService openBaoPkiService,
                            TawqiProperties properties) {
        this.service = service;
        this.openBaoPkiService = openBaoPkiService;
        this.properties = properties;
    }

    @ModelAttribute
    void common(Model model) {
        model.addAttribute("institutionName", properties.institution().name());
        model.addAttribute("verifyHost", properties.hosts().verify());
    }

    /** Target of the QR code printed on every document. */
    @GetMapping("/d/{token}")
    public String document(@PathVariable String token, Model model, HttpServletResponse response) {
        return service.byToken(token)
                .map(doc -> {
                    model.addAttribute("doc", doc);
                    return "verify/document";
                })
                .orElseGet(() -> {
                    response.setStatus(HttpServletResponse.SC_NOT_FOUND);
                    return "verify/not-found";
                });
    }

    /** The original signed PDF, shown inline for comparison with the paper copy. */
    @GetMapping("/d/{token}/dokumen.pdf")
    public ResponseEntity<byte[]> signedPdf(@PathVariable String token) {
        return service.signedPdf(token)
                .map(f -> ResponseEntity.ok()
                        .contentType(MediaType.APPLICATION_PDF)
                        .header(HttpHeaders.CONTENT_DISPOSITION,
                                ContentDisposition.inline().filename(f.documentCode() + ".pdf").build().toString())
                        .cacheControl(CacheControl.noStore())
                        .body(f.content()))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/verify")
    public String uploadForm() {
        return "verify/upload";
    }

    /** Checks an uploaded PDF. A PDF issued here redirects to its document page; nothing is stored. */
    @PostMapping("/verify")
    public String upload(@RequestParam("file") MultipartFile file, Model model) throws IOException {
        if (file.isEmpty()) {
            model.addAttribute("missingFile", true);
            return "verify/upload";
        }
        UploadCheck check = service.checkUpload(file.getBytes());
        if (check.document().isPresent()) {
            return "redirect:/d/" + check.document().get().verificationToken();
        }
        model.addAttribute("check", check.result());
        return "verify/upload";
    }

    /** CRL of the issuing CA, DER (RFC 5280), referenced from every signer certificate. */
    @GetMapping("/crl")
    public ResponseEntity<byte[]> crl() {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/pkix-crl"))
                .cacheControl(CacheControl.noCache())
                .body(pemToDer(openBaoPkiService.getCrlPem()));
    }

    /** Issuing CA certificate, PEM, referenced from every signer certificate. */
    @GetMapping("/ca.pem")
    public ResponseEntity<String> caCertificate() {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/x-pem-file"))
                .body(openBaoPkiService.getCaCertificatePem());
    }

    private static byte[] pemToDer(String pem) {
        String base64 = pem.replaceAll("-----(BEGIN|END) [A-Z0-9 ]+-----", "").replaceAll("\\s", "");
        return Base64.getDecoder().decode(base64.getBytes(StandardCharsets.US_ASCII));
    }
}
