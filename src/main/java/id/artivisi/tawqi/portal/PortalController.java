package id.artivisi.tawqi.portal;

import id.artivisi.tawqi.config.TawqiProperties;
import id.artivisi.tawqi.service.Exceptions.ConflictException;
import id.artivisi.tawqi.service.Exceptions.InvalidRequestException;
import id.artivisi.tawqi.service.Exceptions.NotPermittedException;
import id.artivisi.tawqi.service.PortalAccountService;
import id.artivisi.tawqi.service.PortalAccountService.ActivationResult;
import id.artivisi.tawqi.service.PortalAccountService.ActivationState;
import id.artivisi.tawqi.service.PortalAccountService.TotpResult;
import id.artivisi.tawqi.service.PortalDocumentService;
import id.artivisi.tawqi.service.PortalDocumentService.Item;
import id.artivisi.tawqi.service.PortalDocumentService.Stage;
import id.artivisi.tawqi.service.QrCodeService;
import id.artivisi.tawqi.service.SigningService;
import id.artivisi.tawqi.service.Totp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Signer portal on the sign host (docs/manual/02-penanda-tangan.md): login with Google,
 * activation (TOTP, consent, certificate), documents waiting for the official, sign and reject.
 */
@Controller
public class PortalController {

    private static final Logger log = LoggerFactory.getLogger(PortalController.class);
    /** Session attributes: TOTP secret shown at enrollment, and the client an activation started from. */
    static final String ENROLLMENT_SECRET = "tawqi.portal.enrollmentSecret";
    static final String ACTIVATION_CLIENT = "tawqi.portal.activationClient";

    private final PortalAccountService accountService;
    private final PortalDocumentService documentService;
    private final SigningService signingService;
    private final QrCodeService qrCodeService;
    private final TawqiProperties properties;

    public PortalController(PortalAccountService accountService, PortalDocumentService documentService,
                            SigningService signingService, QrCodeService qrCodeService, TawqiProperties properties) {
        this.accountService = accountService;
        this.documentService = documentService;
        this.signingService = signingService;
        this.qrCodeService = qrCodeService;
        this.properties = properties;
    }

    @ModelAttribute
    void common(Model model, @AuthenticationPrincipal PortalUser user) {
        model.addAttribute("institutionName", properties.institution().name());
        if (user != null) {
            model.addAttribute("userEmail", user.email());
        }
    }

    // ---------------------------------------------------------------- login

    @GetMapping("/masuk")
    public String login(@RequestParam(name = "ditolak", required = false) String refusal,
                        @AuthenticationPrincipal PortalUser user, Model model) {
        if (user != null) {
            return "redirect:/";
        }
        model.addAttribute("refusal", refusal);
        model.addAttribute("allowedDomains", properties.portal().allowedEmailDomains());
        return "portal/masuk";
    }

    @GetMapping("/")
    public String home(@AuthenticationPrincipal PortalUser user) {
        return accountService.activationState(user.accountId()).complete() ? "redirect:/dokumen" : "redirect:/aktivasi";
    }

    // ---------------------------------------------------------------- activation

    @GetMapping("/aktivasi")
    public String activation(@AuthenticationPrincipal PortalUser user,
                             @RequestParam(name = "client", required = false) String client,
                             HttpSession session, Model model) {
        if (client != null) {
            session.setAttribute(ACTIVATION_CLIENT, client);
        }
        ActivationState state = accountService.activationState(user.accountId());
        model.addAttribute("state", state);
        model.addAttribute("consentStatement", PortalAccountService.CONSENT_STATEMENT);
        model.addAttribute("returnUrl", accountService.returnUrl((String) session.getAttribute(ACTIVATION_CLIENT)));
        if (!state.complete() && !state.account().isTotpEnrolled()) {
            String secret = (String) session.getAttribute(ENROLLMENT_SECRET);
            if (secret == null) {
                secret = Totp.newSecret();
                session.setAttribute(ENROLLMENT_SECRET, secret);
            }
            String uri = Totp.otpauthUri(properties.institution().name(), user.email(), secret);
            model.addAttribute("totpQr", "data:image/png;base64,"
                    + Base64.getEncoder().encodeToString(qrCodeService.generateQrCodePng(uri, 240, 240)));
            model.addAttribute("totpSecret", secret.replaceAll("(.{4})(?!$)", "$1 "));
        }
        return "portal/aktivasi";
    }

    @PostMapping("/aktivasi")
    public String activate(@AuthenticationPrincipal PortalUser user,
                           @RequestParam(name = "kode", required = false) String code,
                           @RequestParam(name = "setuju", defaultValue = "false") boolean consent,
                           HttpSession session, HttpServletRequest request, RedirectAttributes redirect) {
        ActivationResult result = accountService.activate(user.accountId(),
                (String) session.getAttribute(ENROLLMENT_SECRET), code, consent, request.getRemoteAddr());
        if (result == ActivationResult.ACTIVATED) {
            session.removeAttribute(ENROLLMENT_SECRET);
            redirect.addFlashAttribute("activated", true);
        } else {
            redirect.addFlashAttribute("activationError", result.name());
        }
        return "redirect:/aktivasi";
    }

    // ---------------------------------------------------------------- documents

    @GetMapping("/dokumen")
    public String documents(@AuthenticationPrincipal PortalUser user, Model model) {
        List<Item> items = documentService.items(user.accountId());
        model.addAttribute("waiting", items.stream().filter(i -> i.stage() == Stage.YOUR_TURN).toList());
        model.addAttribute("upcoming", items.stream().filter(i -> i.stage() == Stage.WAITING_FOR_EARLIER).toList());
        model.addAttribute("history", items.stream()
                .filter(i -> i.stage() != Stage.YOUR_TURN && i.stage() != Stage.WAITING_FOR_EARLIER).toList());
        model.addAttribute("activationPending", !accountService.activationState(user.accountId()).complete());
        return "portal/dokumen";
    }

    @GetMapping("/dokumen/{id}")
    public String document(@AuthenticationPrincipal PortalUser user, @PathVariable UUID id, Model model) {
        model.addAttribute("item", documentService.item(user.accountId(), id));
        model.addAttribute("pages", documentService.pageCount(user.accountId(), id));
        return "portal/dokumen-detail";
    }

    @GetMapping(path = "/dokumen/{id}/halaman/{page}", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> page(@AuthenticationPrincipal PortalUser user, @PathVariable UUID id,
                                       @PathVariable int page) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(documentService.pagePng(user.accountId(), id, page));
    }

    @GetMapping(path = "/dokumen/{id}/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> pdf(@AuthenticationPrincipal PortalUser user, @PathVariable UUID id) {
        Item item = documentService.item(user.accountId(), id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline().filename(item.documentCode() + ".pdf").build().toString())
                .cacheControl(CacheControl.noStore())
                .body(documentService.currentPdf(user.accountId(), id));
    }

    @PostMapping("/dokumen/{id}/tandatangan")
    public String sign(@AuthenticationPrincipal PortalUser user, @PathVariable UUID id,
                       @RequestParam(name = "kode", required = false) String code,
                       @RequestParam(name = "setuju", defaultValue = "false") boolean read,
                       HttpServletRequest request, RedirectAttributes redirect) {
        Item item = documentService.item(user.accountId(), id);
        if (item.stage() != Stage.YOUR_TURN) {
            redirect.addFlashAttribute("signError", "NOT_YOUR_TURN");
            return "redirect:/dokumen/" + id;
        }
        if (!read) {
            redirect.addFlashAttribute("signError", "NOT_CONFIRMED");
            return "redirect:/dokumen/" + id;
        }
        TotpResult totp = accountService.verifyTotp(user.accountId(), code, request.getRemoteAddr());
        if (totp != TotpResult.ACCEPTED) {
            redirect.addFlashAttribute("signError", "TOTP_" + totp.name());
            return "redirect:/dokumen/" + id;
        }
        try {
            signingService.sign(id, item.signerUsername(), request.getRemoteAddr());
            redirect.addFlashAttribute("signed", true);
        } catch (NotPermittedException | ConflictException | InvalidRequestException e) {
            // Typed values only: the message carries document text and is shown on the page instead.
            log.warn("Portal sign of document {} by account {} refused: {}", id, user.accountId(),
                    e.getClass().getSimpleName());
            redirect.addFlashAttribute("signError", "REFUSED");
            redirect.addFlashAttribute("signErrorDetail", e.getMessage());
        }
        return "redirect:/dokumen/" + id;
    }

    @PostMapping("/dokumen/{id}/tolak")
    public String reject(@AuthenticationPrincipal PortalUser user, @PathVariable UUID id,
                         @RequestParam(name = "alasan", required = false) String reason,
                         HttpServletRequest request, RedirectAttributes redirect) {
        Item item = documentService.item(user.accountId(), id);
        if (item.stage() != Stage.YOUR_TURN && item.stage() != Stage.WAITING_FOR_EARLIER) {
            redirect.addFlashAttribute("rejectError", "NOT_OPEN");
            return "redirect:/dokumen/" + id;
        }
        if (reason == null || reason.isBlank()) {
            redirect.addFlashAttribute("rejectError", "REASON_REQUIRED");
            return "redirect:/dokumen/" + id;
        }
        try {
            signingService.reject(id, item.signerUsername(), reason.trim(), request.getRemoteAddr());
            redirect.addFlashAttribute("rejected", true);
        } catch (NotPermittedException | ConflictException | InvalidRequestException e) {
            log.warn("Portal reject of document {} by account {} refused: {}", id, user.accountId(),
                    e.getClass().getSimpleName());
            redirect.addFlashAttribute("rejectError", "REFUSED");
        }
        return "redirect:/dokumen/" + id;
    }
}
