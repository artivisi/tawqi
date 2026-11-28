package id.artivisi.tawqi.admin;

import id.artivisi.tawqi.domain.Document;
import id.artivisi.tawqi.domain.DocumentStatus;
import id.artivisi.tawqi.domain.MailMessage;
import id.artivisi.tawqi.domain.WebhookDelivery;
import id.artivisi.tawqi.portal.PortalUser;
import id.artivisi.tawqi.service.AdminQueryService;
import id.artivisi.tawqi.service.AdminQueryService.AuditFilter;
import id.artivisi.tawqi.service.AdminQueryService.AuditRow;
import id.artivisi.tawqi.service.MailService;
import id.artivisi.tawqi.service.SigningService;
import id.artivisi.tawqi.service.StorageService;
import id.artivisi.tawqi.service.WebhookService;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Overview, documents (manual §4), audit log (§5), email and webhook delivery, system status. */
@Controller
public class AdminRecordsController {

    private final AdminQueryService queries;
    private final SigningService signingService;
    private final StorageService storageService;
    private final MailService mailService;
    private final WebhookService webhookService;

    public AdminRecordsController(AdminQueryService queries, SigningService signingService,
                                  StorageService storageService, MailService mailService,
                                  WebhookService webhookService) {
        this.queries = queries;
        this.signingService = signingService;
        this.storageService = storageService;
        this.mailService = mailService;
        this.webhookService = webhookService;
    }

    @GetMapping("/admin")
    public String overview(Model model) {
        model.addAttribute("overview", queries.overview());
        return "admin/ringkasan";
    }

    // ---------------------------------------------------------------- documents

    @GetMapping("/admin/dokumen")
    public String documents(@RequestParam(name = "q", required = false) String query,
                            @RequestParam(name = "status", required = false) DocumentStatus status,
                            @RequestParam(name = "halaman", defaultValue = "0") int page, Model model) {
        model.addAttribute("q", query);
        model.addAttribute("status", status);
        model.addAttribute("statuses", DocumentStatus.values());
        model.addAttribute("result", queries.documents(query, status, Math.max(page, 0)));
        return "admin/dokumen";
    }

    @GetMapping("/admin/dokumen/{id}")
    public String document(@PathVariable UUID id, Model model) {
        model.addAttribute("doc", queries.document(id));
        return "admin/dokumen-detail";
    }

    /** The signed PDF once issued, otherwise the PDF as submitted. */
    @GetMapping(path = "/admin/dokumen/{id}/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> pdf(@PathVariable UUID id) {
        Document doc = signingService.document(id);
        boolean issued = doc.getStatus() == DocumentStatus.SIGNED || doc.getStatus() == DocumentStatus.REVOKED;
        byte[] pdf = issued ? signingService.signedPdf(doc) : storageService.read(doc.getStoragePath());
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline().filename(doc.getDocumentCode() + ".pdf").build().toString())
                .cacheControl(CacheControl.noStore())
                .body(pdf);
    }

    @PostMapping("/admin/dokumen/{id}/cabut")
    public String revoke(@PathVariable UUID id, @RequestParam(name = "reason", required = false) String reason,
                         @AuthenticationPrincipal PortalUser user, HttpServletRequest request,
                         RedirectAttributes redirect) {
        return Actor.change(redirect, "/admin/dokumen/" + id,
                "Dokumen dicabut. Halaman verifikasi menampilkan status dicabut beserta alasannya.",
                () -> signingService.revoke(id, reason == null ? null : reason.trim(), Actor.email(user),
                        Actor.ip(request)));
    }

    // ---------------------------------------------------------------- audit log

    @GetMapping("/admin/audit")
    public String audit(@RequestParam(name = "dari", required = false)
                        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                        @RequestParam(name = "sampai", required = false)
                        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                        @RequestParam(name = "aktor", required = false) String actor,
                        @RequestParam(name = "aksi", required = false) String action,
                        @RequestParam(name = "halaman", defaultValue = "0") int page, Model model) {
        model.addAttribute("from", from);
        model.addAttribute("to", to);
        model.addAttribute("actor", actor);
        model.addAttribute("action", action);
        model.addAttribute("result", queries.audit(new AuditFilter(from, to, actor, action), Math.max(page, 0)));
        return "admin/audit";
    }

    @GetMapping(path = "/admin/audit.csv")
    public ResponseEntity<byte[]> auditCsv(@RequestParam(name = "dari", required = false)
                                           @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                           @RequestParam(name = "sampai", required = false)
                                           @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                           @RequestParam(name = "aktor", required = false) String actor,
                                           @RequestParam(name = "aksi", required = false) String action) {
        List<AuditRow> rows = queries.auditExport(new AuditFilter(from, to, actor, action));
        StringBuilder csv = new StringBuilder("created_at,actor,action,entity_type,entity_id,ip_address,details\r\n");
        for (AuditRow r : rows) {
            csv.append(String.join(",", cell(r.createdAt().toString()), cell(r.actor()), cell(r.action()),
                    cell(r.entityType()), cell(r.entityId().toString()), cell(r.ipAddress()), cell(r.details())))
                    .append("\r\n");
        }
        String name = "audit-log" + (from == null ? "" : "-" + from) + (to == null ? "" : "-" + to) + ".csv";
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString())
                .cacheControl(CacheControl.noStore())
                .body(csv.toString().getBytes(StandardCharsets.UTF_8));
    }

    /**
     * One CSV field (RFC 4180). A value starting with = + - @ or a control character gets a
     * leading apostrophe, so a spreadsheet opens it as text instead of a formula.
     */
    static String cell(String value) {
        if (value == null) {
            return "";
        }
        String v = value;
        if (!v.isEmpty() && "=+-@\t\r".indexOf(v.charAt(0)) >= 0) {
            v = "'" + v;
        }
        return "\"" + v.replace("\"", "\"\"") + "\"";
    }

    // ---------------------------------------------------------------- delivery

    @GetMapping("/admin/pengiriman")
    public String delivery(Model model) {
        model.addAttribute("failedMails", queries.mails(MailMessage.Status.FAILED));
        model.addAttribute("pendingMails", queries.mails(MailMessage.Status.PENDING));
        model.addAttribute("failedWebhooks", queries.webhooks(WebhookDelivery.Status.FAILED));
        model.addAttribute("pendingWebhooks", queries.webhooks(WebhookDelivery.Status.PENDING));
        return "admin/pengiriman";
    }

    @PostMapping("/admin/pengiriman/email/{id}/ulang")
    public String retryMail(@PathVariable UUID id, @AuthenticationPrincipal PortalUser user,
                            HttpServletRequest request, RedirectAttributes redirect) {
        return Actor.change(redirect, "/admin/pengiriman", "Email dijadwalkan ulang.",
                () -> mailService.retry(id, Actor.email(user), Actor.ip(request)));
    }

    @PostMapping("/admin/pengiriman/webhook/{id}/ulang")
    public String retryWebhook(@PathVariable UUID id, @AuthenticationPrincipal PortalUser user,
                               HttpServletRequest request, RedirectAttributes redirect) {
        return Actor.change(redirect, "/admin/pengiriman", "Webhook dikirim ulang.",
                () -> webhookService.retry(id, Actor.email(user), Actor.ip(request)));
    }

    // ---------------------------------------------------------------- system

    @GetMapping("/admin/sistem")
    public String system(Model model) {
        model.addAttribute("system", queries.system());
        model.addAttribute("clients", queries.clientHealth());
        return "admin/sistem";
    }
}
