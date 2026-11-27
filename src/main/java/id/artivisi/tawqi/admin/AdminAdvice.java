package id.artivisi.tawqi.admin;

import id.artivisi.tawqi.portal.PortalUser;
import id.artivisi.tawqi.service.AdminService;
import id.artivisi.tawqi.service.Exceptions.NotFoundException;
import id.artivisi.tawqi.service.Exceptions.NotPermittedException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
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

    public AdminAdvice(AdminService adminService) {
        this.adminService = adminService;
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

    @ExceptionHandler(NotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public String notFound() {
        return "error/404";
    }
}
