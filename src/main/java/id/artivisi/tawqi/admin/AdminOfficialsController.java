package id.artivisi.tawqi.admin;

import id.artivisi.tawqi.config.TawqiProperties;
import id.artivisi.tawqi.domain.SignerType;
import id.artivisi.tawqi.portal.PortalSession;
import id.artivisi.tawqi.portal.PortalUser;
import id.artivisi.tawqi.service.AdminQueryService;
import id.artivisi.tawqi.service.AdminService;
import id.artivisi.tawqi.service.SignerManagementLock;
import id.artivisi.tawqi.service.AdminService.InstitutionalRegistration;
import id.artivisi.tawqi.service.Exceptions.ConflictException;
import id.artivisi.tawqi.service.Exceptions.InvalidRequestException;
import id.artivisi.tawqi.service.PositionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.LocalDate;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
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
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Positions and their holders (manual §1, §2), officials' accounts, institutional keys (§3.1) and admins. */
@Controller
public class AdminOfficialsController {

    private final AdminService adminService;
    private final AdminQueryService queries;
    private final TawqiProperties properties;
    private final PortalSession portalSession;
    private final SignerManagementLock lock;

    public AdminOfficialsController(AdminService adminService, AdminQueryService queries,
                                    TawqiProperties properties, PortalSession portalSession,
                                    SignerManagementLock lock) {
        this.lock = lock;
        this.adminService = adminService;
        this.queries = queries;
        this.properties = properties;
        this.portalSession = portalSession;
    }

    // ---------------------------------------------------------------- officials

    @GetMapping("/admin/pejabat")
    public String accounts(Model model) {
        model.addAttribute("accounts", queries.accounts());
        model.addAttribute("allowedDomains", properties.portal().allowedEmailDomains());
        return "admin/pejabat";
    }

    @GetMapping("/admin/pejabat/{id}")
    public String account(@PathVariable UUID id, Model model) {
        model.addAttribute("account", queries.account(id));
        return "admin/pejabat-detail";
    }

    // ---------------------------------------------------------------- positions

    @GetMapping("/admin/jabatan")
    public String positions(Model model) {
        model.addAttribute("positions", queries.positions());
        return "admin/jabatan";
    }

    public record PositionForm(String code, String title, List<String> documentTypes, List<String> apiClients) {
    }

    @GetMapping("/admin/jabatan/baru")
    public String newPosition(Model model) {
        return positionForm(model, new PositionForm(null, null, List.of(), List.of()), null);
    }

    @PostMapping("/admin/jabatan")
    public String createPosition(@ModelAttribute PositionForm form, @AuthenticationPrincipal PortalUser user,
                                 HttpServletRequest request, Model model, RedirectAttributes redirect) {
        try {
            var position = adminService.createPosition(new PositionService.NewPosition(trim(form.code()),
                    trim(form.title()), Actor.set(form.documentTypes()), Actor.set(form.apiClients())),
                    Actor.email(user), Actor.ip(request));
            redirect.addFlashAttribute(Actor.DONE, "Jabatan " + position.getPosition() + " dibuat. Tetapkan "
                    + "pemegangnya dari SK pengangkatan.");
            return "redirect:/admin/penanda-tangan/" + position.getId();
        } catch (InvalidRequestException | ConflictException | IllegalArgumentException e) {
            return positionForm(model, form, e.getMessage());
        }
    }

    private String positionForm(Model model, PositionForm form, String error) {
        model.addAttribute("form", form);
        model.addAttribute("error", error);
        model.addAttribute("documentTypes", queries.documentTypes());
        model.addAttribute("clients", queries.clients().stream().filter(c -> !c.revoked()).toList());
        return "admin/jabatan-baru";
    }

    /** Appointment of a holder, from the SK; the SK PDF is uploaded with it. */
    public record AppointmentForm(String email, String displayName, String nip, String nidn, String skNumber,
                                  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate skDate,
                                  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate termStart,
                                  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate termEnd,
                                  boolean emailNamedInSk, String emergencyReason) {
    }

    @PostMapping("/admin/penanda-tangan/{id}/pemegang")
    public String appoint(@PathVariable UUID id, @ModelAttribute AppointmentForm form,
                          @RequestParam(name = "skFile", required = false) MultipartFile skFile,
                          @AuthenticationPrincipal PortalUser user, HttpServletRequest request,
                          HttpServletResponse response, Model model, RedirectAttributes redirect) {
        try {
            byte[] sk = skFile == null ? null : skFile.getBytes();
            var holder = lock.guarded("appoint", "Signer", id, form.emergencyReason(), Actor.email(user),
                    Actor.ip(request), () -> adminService.appoint(new PositionService.Appointment(id, form.email(),
                    trim(form.displayName()), trim(form.nip()),
                    Optional.ofNullable(trim(form.nidn())).filter(n -> !n.isEmpty()), trim(form.skNumber()),
                    form.skDate(), form.termStart(), form.termEnd(), sk, form.emailNamedInSk(), false),
                    Actor.email(user), Actor.ip(request)));
            String done = holder.getDisplayName() + " ditetapkan sebagai " + holder.getPosition()
                    + ". Undangan aktivasi dikirim ke " + holder.getPortalAccount().getEmail() + ".";
            if (holder.getPortalAccount().getId().equals(user.accountId())) {
                // The admin appointed themselves: the session gains the official role now, not at the next login.
                portalSession.refresh(user, request, response);
                done += " Untuk aktivasi, ubah peran ke Pejabat dengan tombol Pejabat di bagian atas halaman.";
            }
            redirect.addFlashAttribute(Actor.DONE, done);
            return "redirect:/admin/penanda-tangan/" + id;
        } catch (InvalidRequestException | ConflictException | IllegalArgumentException e) {
            model.addAttribute("appointment", form);
            model.addAttribute("error", e.getMessage());
            return signer(id, model);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read the uploaded SK", e);
        }
    }

    @PostMapping("/admin/pemegang/{id}/akhiri")
    public String endHolder(@PathVariable UUID id, @RequestParam(name = "positionId") UUID positionId,
                            @RequestParam(name = "reason", required = false) String reason,
                            @RequestParam(name = "emergencyReason", required = false) String emergencyReason,
                            @AuthenticationPrincipal PortalUser user, HttpServletRequest request,
                            RedirectAttributes redirect) {
        return Actor.change(redirect, "/admin/penanda-tangan/" + positionId,
                "Pemegang jabatan diakhiri, sertifikatnya dicabut, dan dokumen yang menunggunya ditolak.",
                () -> lock.guarded("end", "PositionHolder", id, emergencyReason, Actor.email(user),
                        Actor.ip(request), () -> {
                            adminService.endHolder(id, reason, Actor.email(user), Actor.ip(request));
                            return null;
                        }));
    }

    /** New name with titles (manual §1.5): certificate superseded, holder activates again. */
    @PostMapping("/admin/pemegang/{id}/nama")
    public String renameHolder(@PathVariable UUID id, @RequestParam(name = "positionId") UUID positionId,
                               @RequestParam(name = "displayName", required = false) String displayName,
                               @RequestParam(name = "reason", required = false) String reason,
                               @RequestParam(name = "emergencyReason", required = false) String emergencyReason,
                               @AuthenticationPrincipal PortalUser user, HttpServletRequest request,
                               RedirectAttributes redirect) {
        return Actor.change(redirect, "/admin/penanda-tangan/" + positionId,
                "Nama diubah. Sertifikat lama dicabut dan undangan aktivasi ulang dikirim.",
                () -> lock.guarded("rename", "PositionHolder", id, emergencyReason, Actor.email(user),
                        Actor.ip(request), () -> {
                            adminService.renameHolder(id, trim(displayName), trim(reason), Actor.email(user),
                                    Actor.ip(request));
                            return null;
                        }));
    }

    /** Corrected NIP and NIDN (manual §1.5); no certificate change. */
    @PostMapping("/admin/pemegang/{id}/nip")
    public String correctHolderIdentifiers(@PathVariable UUID id, @RequestParam(name = "positionId") UUID positionId,
                                           @RequestParam(name = "nip", required = false) String nip,
                                           @RequestParam(name = "nidn", required = false) String nidn,
                                           @RequestParam(name = "reason", required = false) String reason,
                                           @RequestParam(name = "emergencyReason", required = false) String emergencyReason,
                                           @AuthenticationPrincipal PortalUser user, HttpServletRequest request,
                                           RedirectAttributes redirect) {
        return Actor.change(redirect, "/admin/penanda-tangan/" + positionId, "NIP dan NIDN dikoreksi.",
                () -> lock.guarded("identifiers", "PositionHolder", id, emergencyReason, Actor.email(user),
                        Actor.ip(request), () -> {
                            adminService.correctHolderIdentifiers(id, trim(nip),
                                    Optional.ofNullable(trim(nidn)).filter(n -> !n.isEmpty()), trim(reason),
                                    Actor.email(user), Actor.ip(request));
                            return null;
                        }));
    }

    /** New title of a position with the same duties (manual §1.6). */
    @PostMapping("/admin/penanda-tangan/{id}/nama-jabatan")
    public String renamePosition(@PathVariable UUID id, @RequestParam(name = "title", required = false) String title,
                                 @RequestParam(name = "reason", required = false) String reason,
                                 @AuthenticationPrincipal PortalUser user, HttpServletRequest request,
                                 RedirectAttributes redirect) {
        return Actor.change(redirect, "/admin/penanda-tangan/" + id,
                "Nama jabatan diubah. Sertifikat pemegangnya dicabut dan undangan aktivasi ulang dikirim.",
                () -> adminService.renamePosition(id, trim(title), trim(reason), Actor.email(user),
                        Actor.ip(request)));
    }

    @GetMapping("/admin/pemegang/{id}/sk.pdf")
    public ResponseEntity<byte[]> appointmentSk(@PathVariable UUID id) {
        var sk = queries.appointmentSk(id);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename(sk.fileName()).build()
                        .toString())
                .body(sk.pdf());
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
        model.addAttribute("navItem", detail.signer().type() == SignerType.PERSONAL ? "jabatan" : "key-institusi");
        model.addAttribute("documentTypes", queries.documentTypes());
        model.addAttribute("allowedDomains", properties.portal().allowedEmailDomains());
        if (!model.containsAttribute("appointment")) {
            model.addAttribute("appointment", new AppointmentForm(null, null, null, null, null, null, null, null, false, null));
        }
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
