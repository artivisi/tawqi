package id.artivisi.tawqi.admin;

import id.artivisi.tawqi.config.TawqiProperties;
import id.artivisi.tawqi.domain.SignerType;
import id.artivisi.tawqi.portal.PortalUser;
import id.artivisi.tawqi.service.AdminQueryService;
import id.artivisi.tawqi.service.AdminService;
import id.artivisi.tawqi.service.AdminService.InstitutionalRegistration;
import id.artivisi.tawqi.service.Exceptions.ConflictException;
import id.artivisi.tawqi.service.Exceptions.InvalidRequestException;
import id.artivisi.tawqi.service.PortalAccountService.IdentityCheck;
import id.artivisi.tawqi.service.PortalAccountService.PersonalSignerRegistration;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Officials (manual §1, §2), institutional keys (§3.1) and admins. */
@Controller
public class AdminOfficialsController {

    private final AdminService adminService;
    private final AdminQueryService queries;
    private final TawqiProperties properties;

    public AdminOfficialsController(AdminService adminService, AdminQueryService queries,
                                    TawqiProperties properties) {
        this.adminService = adminService;
        this.queries = queries;
        this.properties = properties;
    }

    // ---------------------------------------------------------------- officials

    @GetMapping("/admin/pejabat")
    public String accounts(Model model) {
        model.addAttribute("accounts", queries.accounts());
        model.addAttribute("allowedDomains", properties.portal().allowedEmailDomains());
        return "admin/pejabat";
    }

    /** One position of one official, from the appointment SK. */
    public record PositionForm(String email, String username, String displayName, String position,
                               String skNumber, @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate skDate,
                               @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate termStart,
                               @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate termEnd,
                               List<String> documentTypes, List<String> apiClients) {
    }

    @GetMapping("/admin/pejabat/baru")
    public String newPosition(@RequestParam(name = "email", required = false) String email, Model model) {
        return positionForm(model, new PositionForm(email, null, null, null, null, null, null, null, List.of(),
                List.of()), null);
    }

    @PostMapping("/admin/pejabat")
    public String registerPosition(@ModelAttribute PositionForm form, @AuthenticationPrincipal PortalUser user,
                                   HttpServletRequest request, Model model, RedirectAttributes redirect) {
        try {
            var account = adminService.registerPosition(new PersonalSignerRegistration(trim(form.username()),
                    trim(form.displayName()), form.email(), trim(form.position()), trim(form.skNumber()),
                    form.skDate(), form.termStart(), form.termEnd(), Actor.set(form.documentTypes()),
                    Actor.set(form.apiClients()), null), Actor.email(user), Actor.ip(request));
            redirect.addFlashAttribute(Actor.DONE, "Jabatan " + form.position() + " didaftarkan. Undangan aktivasi "
                    + "dikirim ke " + account.getEmail() + ".");
            return "redirect:/admin/pejabat/" + account.getId();
        } catch (InvalidRequestException | ConflictException | IllegalArgumentException e) {
            return positionForm(model, form, e.getMessage());
        }
    }

    private String positionForm(Model model, PositionForm form, String error) {
        model.addAttribute("form", form);
        model.addAttribute("error", error);
        model.addAttribute("documentTypes", queries.documentTypes());
        model.addAttribute("clients", queries.clients().stream().filter(c -> !c.revoked()).toList());
        model.addAttribute("allowedDomains", properties.portal().allowedEmailDomains());
        return "admin/pejabat-baru";
    }

    @GetMapping("/admin/pejabat/{id}")
    public String account(@PathVariable UUID id, Model model) {
        model.addAttribute("account", queries.account(id));
        model.addAttribute("now", LocalDateTime.now(properties.institution().timeZone()).withSecond(0).withNano(0));
        return "admin/pejabat-detail";
    }

    @PostMapping("/admin/pejabat/{id}/identitas")
    public String identityCheck(@PathVariable UUID id,
                                @RequestParam(name = "checkedAt", required = false)
                                @DateTimeFormat(pattern = "yyyy-MM-dd'T'HH:mm") LocalDateTime checkedAt,
                                @RequestParam(name = "checkedBy", required = false) String checkedBy,
                                @RequestParam(name = "documents", required = false) String documents,
                                @AuthenticationPrincipal PortalUser user, HttpServletRequest request,
                                RedirectAttributes redirect) {
        return Actor.change(redirect, "/admin/pejabat/" + id, "Pemeriksaan identitas dicatat.",
                () -> adminService.recordIdentityCheck(id, new IdentityCheck(checkedAt == null ? null
                        : checkedAt.atZone(properties.institution().timeZone()).toInstant(), checkedBy, documents),
                        Actor.email(user), Actor.ip(request)));
    }

    @PostMapping("/admin/pejabat/{id}/reset-authenticator")
    public String resetTotp(@PathVariable UUID id, @AuthenticationPrincipal PortalUser user,
                            HttpServletRequest request, RedirectAttributes redirect) {
        return Actor.change(redirect, "/admin/pejabat/" + id,
                "Authenticator dihapus. Pejabat mendaftarkan ponsel baru di halaman aktivasi.",
                () -> adminService.resetTotp(id, Actor.email(user), Actor.ip(request)));
    }

    @PostMapping("/admin/pejabat/{id}/cabut-admin")
    public String revokeAdmin(@PathVariable UUID id, @AuthenticationPrincipal PortalUser user,
                              HttpServletRequest request, RedirectAttributes redirect) {
        return Actor.change(redirect, "/admin/pejabat/" + id, "Peran admin dicabut.",
                () -> adminService.revokeAdmin(id, Actor.email(user), Actor.ip(request)));
    }

    @GetMapping("/admin/admin")
    public String admins(Model model) {
        model.addAttribute("admins", queries.admins());
        model.addAttribute("allowedDomains", properties.portal().allowedEmailDomains());
        return "admin/admin";
    }

    @PostMapping("/admin/admin/{id}/cabut")
    public String revokeAdminFromList(@PathVariable UUID id, @AuthenticationPrincipal PortalUser user,
                                      HttpServletRequest request, RedirectAttributes redirect) {
        return Actor.change(redirect, "/admin/admin", "Peran admin dicabut.",
                () -> adminService.revokeAdmin(id, Actor.email(user), Actor.ip(request)));
    }

    /** Grants the admin role by email; creates the account when the person holds no position. */
    @PostMapping("/admin/admin")
    public String grantAdmin(@RequestParam(name = "email", required = false) String email,
                             @AuthenticationPrincipal PortalUser user, HttpServletRequest request,
                             RedirectAttributes redirect) {
        return Actor.change(redirect, "/admin/admin", "Peran admin diberikan kepada " + email + ".",
                () -> adminService.grantAdmin(email, Actor.email(user), Actor.ip(request)));
    }

    // ---------------------------------------------------------------- signers

    @GetMapping("/admin/penanda-tangan/{id}")
    public String signer(@PathVariable UUID id, Model model) {
        var detail = queries.signer(id);
        model.addAttribute("detail", detail);
        model.addAttribute("navItem", detail.signer().type() == SignerType.PERSONAL
                ? "pejabat" : "key-institusi");
        model.addAttribute("documentTypes", queries.documentTypes());
        return "admin/penanda-tangan";
    }

    @PostMapping("/admin/penanda-tangan/{id}/jenis-dokumen")
    public String signerDocumentTypes(@PathVariable UUID id,
                                      @RequestParam(name = "documentTypes", required = false) List<String> codes,
                                      @AuthenticationPrincipal PortalUser user, HttpServletRequest request,
                                      RedirectAttributes redirect) {
        return Actor.change(redirect, "/admin/penanda-tangan/" + id, "Jenis dokumen diperbarui.",
                () -> adminService.replaceSignerDocumentTypes(id, Actor.set(codes), Actor.email(user),
                        Actor.ip(request)));
    }

    @PostMapping("/admin/penanda-tangan/{id}/akhiri")
    public String endSigner(@PathVariable UUID id, @RequestParam(name = "reason", required = false) String reason,
                            @AuthenticationPrincipal PortalUser user, HttpServletRequest request,
                            RedirectAttributes redirect) {
        return Actor.change(redirect, "/admin/penanda-tangan/" + id,
                "Penanda tangan dihentikan dan sertifikatnya dicabut.",
                () -> adminService.endSigner(id, reason, Actor.email(user), Actor.ip(request)));
    }

    // ---------------------------------------------------------------- institutional keys

    @GetMapping("/admin/key-institusi")
    public String institutionalKeys(Model model) {
        model.addAttribute("signers", queries.institutionalSigners());
        return "admin/key-institusi";
    }

    public record InstitutionalForm(String username, String displayName, String unitName, String skNumber,
                                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate skDate,
                                    String accountablePosition, List<String> documentTypes,
                                    List<String> apiClients) {
    }

    @GetMapping("/admin/key-institusi/baru")
    public String newInstitutionalKey(Model model) {
        return institutionalForm(model, new InstitutionalForm(null, null, null, null, null, null, List.of(),
                List.of()), null);
    }

    @PostMapping("/admin/key-institusi")
    public String createInstitutionalKey(@ModelAttribute InstitutionalForm form,
                                         @AuthenticationPrincipal PortalUser user, HttpServletRequest request,
                                         Model model, RedirectAttributes redirect) {
        try {
            var signer = adminService.createInstitutional(new InstitutionalRegistration(trim(form.username()),
                    trim(form.displayName()), form.unitName(), form.skNumber(), form.skDate(),
                    form.accountablePosition(), Actor.set(form.documentTypes()), Actor.set(form.apiClients())),
                    Actor.email(user), Actor.ip(request));
            redirect.addFlashAttribute(Actor.DONE, "Tanda tangan otomatis dibuat dan sertifikatnya diterbitkan.");
            return "redirect:/admin/penanda-tangan/" + signer.getId();
        } catch (InvalidRequestException | ConflictException | IllegalArgumentException e) {
            return institutionalForm(model, form, e.getMessage());
        }
    }

    private String institutionalForm(Model model, InstitutionalForm form, String error) {
        model.addAttribute("form", form);
        model.addAttribute("error", error);
        model.addAttribute("documentTypes", queries.documentTypes());
        model.addAttribute("clients", queries.clients().stream().filter(c -> !c.revoked()).toList());
        return "admin/key-institusi-baru";
    }

    private static String trim(String s) {
        return s == null ? null : s.trim();
    }
}
