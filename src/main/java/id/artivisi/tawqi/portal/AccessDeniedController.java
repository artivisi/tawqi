package id.artivisi.tawqi.portal;

import id.artivisi.tawqi.portal.PortalUser.Role;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * The 403 page of the sign host (forwarded by {@link PortalAccessDeniedHandler}): which role the
 * refused page needs, the role the person acts in, and the switch when they hold the needed role.
 */
@Controller
public class AccessDeniedController {

    public static final String PATH = "/akses-ditolak";

    // Any method: a refused POST (e.g. /peran) is forwarded here as a POST.
    @RequestMapping(PATH)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public String denied(@AuthenticationPrincipal PortalUser user, HttpServletRequest request, Model model) {
        String uri = (String) request.getAttribute(RequestDispatcher.FORWARD_REQUEST_URI);
        String path = uri == null ? "" : uri.substring(request.getContextPath().length());
        Role needed = path.equals("/admin") || path.startsWith("/admin/") ? Role.ADMIN
                : path.equals("/peran") || path.isEmpty() || path.equals(PATH) ? null : Role.SIGNER;
        model.addAttribute("neededRole", needed == null ? null : needed.name());
        model.addAttribute("canSwitch", needed != null && needed != user.activeRole() && user.roles().contains(needed));
        return "portal/akses-ditolak";
    }
}
