package id.artivisi.tawqi.portal;

import id.artivisi.tawqi.portal.PortalUser.Role;
import id.artivisi.tawqi.service.AuditService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Switches the active role of a person who is both an official and an admin. The roles are read
 * from the database, not from the login, so a position or admin role granted during the session
 * counts and a revoked one does not. The session's authentication is replaced by one granting
 * only the chosen role; the switch is audited.
 */
@Controller
public class RoleController {

    private final PortalSession portalSession;
    private final AuditService auditService;

    public RoleController(PortalSession portalSession, AuditService auditService) {
        this.portalSession = portalSession;
        this.auditService = auditService;
    }

    @PostMapping("/peran")
    public String switchRole(@AuthenticationPrincipal PortalUser user, @RequestParam("peran") Role role,
                             HttpServletRequest request, HttpServletResponse response) {
        PortalUser current = portalSession.refresh(user, request, response)
                .orElseThrow(() -> new AccessDeniedException(user.email() + " holds no role"));
        if (!current.roles().contains(role)) {
            throw new AccessDeniedException(user.email() + " cannot act as " + role);
        }
        if (role != current.activeRole()) {
            portalSession.replace(current.actingAs(role), request, response);
            auditService.log("PortalAccount", user.accountId(), "ROLE_SWITCHED", user.email(),
                    Map.of("from", current.activeRole().name(), "to", role.name()), request.getRemoteAddr());
        }
        return role == Role.ADMIN ? "redirect:/admin" : "redirect:/";
    }
}
