package id.artivisi.tawqi.portal;

import id.artivisi.tawqi.config.TawqiProperties;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/** Header and navigation data shared by the portal and admin pages on the sign host. */
@ControllerAdvice(basePackages = {"id.artivisi.tawqi.portal", "id.artivisi.tawqi.admin"})
public class PortalModelAdvice {

    private final TawqiProperties properties;

    public PortalModelAdvice(TawqiProperties properties) {
        this.properties = properties;
    }

    @ModelAttribute
    void common(Model model, @AuthenticationPrincipal PortalUser user, HttpServletRequest request) {
        model.addAttribute("institutionName", properties.institution().name());
        model.addAttribute("ssoName", properties.portal().sso().name());
        model.addAttribute("currentPath", request.getRequestURI().substring(request.getContextPath().length()));
        if (user != null) {
            model.addAttribute("userEmail", user.email());
            model.addAttribute("activeRole", user.activeRole().name());
            model.addAttribute("canSwitchRole", user.roles().size() > 1);
        }
    }
}
