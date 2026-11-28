package id.artivisi.tawqi.admin;

import id.artivisi.tawqi.config.TawqiProperties;
import id.artivisi.tawqi.portal.PortalUser;
import id.artivisi.tawqi.service.AdminQueryService;
import id.artivisi.tawqi.service.AdminService;
import id.artivisi.tawqi.service.ApiClientService;
import id.artivisi.tawqi.service.ApiClientService.IssuedCredentials;
import id.artivisi.tawqi.service.Exceptions.ConflictException;
import id.artivisi.tawqi.service.Exceptions.InvalidRequestException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Client applications and their API keys (manual §3.2), and document types. */
@Controller
public class AdminApplicationsController {

    private final AdminService adminService;
    private final ApiClientService apiClientService;
    private final AdminQueryService queries;
    private final TawqiProperties properties;

    public AdminApplicationsController(AdminService adminService, ApiClientService apiClientService,
                                       AdminQueryService queries, TawqiProperties properties) {
        this.adminService = adminService;
        this.apiClientService = apiClientService;
        this.queries = queries;
        this.properties = properties;
    }

    // ---------------------------------------------------------------- applications

    @GetMapping("/admin/aplikasi")
    public String clients(Model model) {
        model.addAttribute("clients", queries.clients());
        return "admin/aplikasi";
    }

    @GetMapping("/admin/aplikasi/baru")
    public String newClient(Model model) {
        return clientForm(model, null, List.of(), null, null);
    }

    /** Shows the API key and webhook secret once, in this response; nothing stores them in plain text. */
    @PostMapping("/admin/aplikasi")
    public String createClient(@RequestParam(name = "name", required = false) String name,
                               @RequestParam(name = "documentTypes", required = false) List<String> documentTypes,
                               @RequestParam(name = "portalReturnUrl", required = false) String returnUrl,
                               @AuthenticationPrincipal PortalUser user, HttpServletRequest request,
                               HttpServletResponse response, Model model) {
        try {
            IssuedCredentials issued = adminService.createApiClient(name == null ? null : name.trim(),
                    Actor.set(documentTypes), returnUrl, Actor.email(user), Actor.ip(request));
            return credentials(model, response, issued, true);
        } catch (InvalidRequestException | ConflictException | IllegalArgumentException e) {
            return clientForm(model, name, documentTypes == null ? List.of() : documentTypes, returnUrl,
                    e.getMessage());
        }
    }

    private String clientForm(Model model, String name, List<String> documentTypes, String returnUrl, String error) {
        model.addAttribute("name", name);
        model.addAttribute("selectedTypes", new TreeSet<>(documentTypes));
        model.addAttribute("portalReturnUrl", returnUrl);
        model.addAttribute("error", error);
        model.addAttribute("documentTypes", queries.documentTypes());
        return "admin/aplikasi-baru";
    }

    @GetMapping("/admin/aplikasi/{id}")
    public String client(@PathVariable UUID id, Model model) {
        model.addAttribute("detail", queries.client(id));
        model.addAttribute("documentTypes", queries.documentTypes());
        model.addAttribute("signers", queries.activeSigners());
        return "admin/aplikasi-detail";
    }

    @PostMapping("/admin/aplikasi/{id}/akses")
    public String access(@PathVariable UUID id,
                         @RequestParam(name = "documentTypes", required = false) List<String> documentTypes,
                         @RequestParam(name = "signers", required = false) List<UUID> signers,
                         @RequestParam(name = "portalReturnUrl", required = false) String returnUrl,
                         @AuthenticationPrincipal PortalUser user, HttpServletRequest request,
                         RedirectAttributes redirect) {
        Set<UUID> signerIds = signers == null ? Set.of() : Set.copyOf(signers);
        return Actor.change(redirect, "/admin/aplikasi/" + id, "Akses aplikasi diperbarui.",
                () -> adminService.updateApiClientAccess(id, Actor.set(documentTypes), signerIds, returnUrl,
                        Actor.email(user), Actor.ip(request)));
    }

    @PostMapping("/admin/aplikasi/{id}/kredensial")
    public String replaceCredentials(@PathVariable UUID id, @AuthenticationPrincipal PortalUser user,
                                     HttpServletRequest request, HttpServletResponse response, Model model,
                                     RedirectAttributes redirect) {
        try {
            return credentials(model, response,
                    apiClientService.replaceCredentials(id, Actor.email(user), Actor.ip(request)), false);
        } catch (ConflictException e) {
            redirect.addFlashAttribute(Actor.ERROR, e.getMessage());
            return "redirect:/admin/aplikasi/" + id;
        }
    }

    @PostMapping("/admin/aplikasi/{id}/cabut")
    public String revoke(@PathVariable UUID id, @AuthenticationPrincipal PortalUser user,
                         HttpServletRequest request, RedirectAttributes redirect) {
        return Actor.change(redirect, "/admin/aplikasi/" + id, "API key dicabut. Aplikasi tidak dapat lagi mengirim dokumen.",
                () -> apiClientService.revoke(id, Actor.email(user), Actor.ip(request)));
    }

    private String credentials(Model model, HttpServletResponse response, IssuedCredentials issued, boolean created) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        model.addAttribute("created", created);
        model.addAttribute("clientId", issued.client().getId());
        model.addAttribute("clientName", issued.client().getName());
        model.addAttribute("apiKey", issued.apiKey());
        model.addAttribute("webhookSecret", issued.webhookSecret());
        model.addAttribute("baseUrl", "https://" + properties.hosts().sign() + "/api/v1/");
        return "admin/aplikasi-kredensial";
    }

    // ---------------------------------------------------------------- document types

    @GetMapping("/admin/jenis-dokumen")
    public String documentTypes(Model model) {
        model.addAttribute("documentTypes", queries.documentTypes());
        return "admin/jenis-dokumen";
    }

    @PostMapping("/admin/jenis-dokumen")
    public String createDocumentType(@RequestParam(name = "code", required = false) String code,
                                     @RequestParam(name = "name", required = false) String name,
                                     @AuthenticationPrincipal PortalUser user, HttpServletRequest request,
                                     RedirectAttributes redirect) {
        String trimmed = code == null ? null : code.trim();
        return Actor.change(redirect, "/admin/jenis-dokumen", "Jenis dokumen " + trimmed + " ditambahkan.",
                () -> adminService.createDocumentType(trimmed, name, Actor.email(user), Actor.ip(request)));
    }

    @PostMapping("/admin/jenis-dokumen/{code}")
    public String renameDocumentType(@PathVariable String code,
                                     @RequestParam(name = "name", required = false) String name,
                                     @AuthenticationPrincipal PortalUser user, HttpServletRequest request,
                                     RedirectAttributes redirect) {
        return Actor.change(redirect, "/admin/jenis-dokumen", "Nama jenis dokumen " + code + " diperbarui.",
                () -> adminService.renameDocumentType(code, name, Actor.email(user), Actor.ip(request)));
    }
}
