package id.artivisi.tawqi.admin;

import id.artivisi.tawqi.portal.PortalUser;
import id.artivisi.tawqi.service.AdminService;
import id.artivisi.tawqi.service.SignerManagementLock;
import id.artivisi.tawqi.service.Exceptions.NotFoundException;
import id.artivisi.tawqi.service.Exceptions.NotPermittedException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Every admin request re-checks the admin role in the database: the role in the session is
 * fixed at login, and an admin removed meanwhile must lose access at once.
 */
@ControllerAdvice(basePackages = "id.artivisi.tawqi.admin")
public class AdminAdvice {

    private final AdminService adminService;
    private final SignerManagementLock lock;

    public AdminAdvice(AdminService adminService, SignerManagementLock lock) {
        this.adminService = adminService;
        this.lock = lock;
    }

    /** True when holders are managed by the client application: the holder forms ask for an emergency reason. */
    @ModelAttribute("signerManagementExternal")
    boolean signerManagementExternal() {
        return lock.external();
    }

    @ModelAttribute
    void requireAdmin(@AuthenticationPrincipal PortalUser user) {
        if (user == null) {
            throw new AccessDeniedException("Not signed in");
        }
        try {
            adminService.requireAdmin(user.accountId());
        } catch (NotPermittedException e) {
            throw new AccessDeniedException(e.getMessage(), e);
        }
    }

    /** Menu groups and their pages, for the two-row admin menu. */
    public enum NavGroup {
        RINGKASAN, PENGATURAN, DATA, SISTEM
    }

    /**
     * The active menu group and page, from the request path. The signer detail page sets
     * {@code navItem} itself (official or automatic signature).
     */
    @ModelAttribute
    void navigation(HttpServletRequest request, Model model) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        String item = path.equals("/admin") ? "ringkasan" : path.substring("/admin/".length()).split("/")[0];
        NavGroup group = switch (item) {
            case "jenis-dokumen", "jabatan", "pejabat", "pemegang", "penanda-tangan", "key-institusi" ->
                    NavGroup.PENGATURAN;
            case "dokumen", "audit", "audit.csv" -> NavGroup.DATA;
            case "aplikasi", "pengiriman", "sistem", "admin", "token-api" -> NavGroup.SISTEM;
            default -> NavGroup.RINGKASAN;
        };
        model.addAttribute("navGroup", group.name());
        model.addAttribute("navItem", item);
    }

    @ExceptionHandler(NotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public String notFound() {
        return "error/404";
    }
}
