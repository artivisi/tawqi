package id.artivisi.tawqi.portal;

import id.artivisi.tawqi.portal.PortalUser.Role;
import id.artivisi.tawqi.service.AdminService;
import id.artivisi.tawqi.service.AuditService;
import id.artivisi.tawqi.service.Exceptions.NotPermittedException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Switches the active role of a person who is both an official and an admin. The session's
 * authentication is replaced by one granting only the chosen role; the switch is audited.
 */
@Controller
public class RoleController {

    private final SecurityContextRepository contextRepository = new HttpSessionSecurityContextRepository();
    private final AdminService adminService;
    private final AuditService auditService;

    public RoleController(AdminService adminService, AuditService auditService) {
        this.adminService = adminService;
        this.auditService = auditService;
    }

    @PostMapping("/peran")
    public String switchRole(@AuthenticationPrincipal PortalUser user, @RequestParam("peran") Role role,
                             HttpServletRequest request, HttpServletResponse response) {
        if (!user.roles().contains(role)) {
            throw new AccessDeniedException(user.email() + " cannot act as " + role);
        }
        if (role == Role.ADMIN) {
            try {
                adminService.requireAdmin(user.accountId());
            } catch (NotPermittedException e) {
                throw new AccessDeniedException(e.getMessage(), e);
            }
        }
        if (role != user.activeRole()) {
            if (!(SecurityContextHolder.getContext().getAuthentication() instanceof OAuth2AuthenticationToken current)) {
                throw new AccessDeniedException(user.email() + " is not signed in with Google");
            }
            PortalUser switched = user.actingAs(role);
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(new OAuth2AuthenticationToken(switched, switched.getAuthorities(),
                    current.getAuthorizedClientRegistrationId()));
            SecurityContextHolder.setContext(context);
            contextRepository.saveContext(context, request, response);
            auditService.log("PortalAccount", user.accountId(), "ROLE_SWITCHED", user.email(),
                    Map.of("from", user.activeRole().name(), "to", role.name()), request.getRemoteAddr());
        }
        return role == Role.ADMIN ? "redirect:/admin" : "redirect:/";
    }
}
