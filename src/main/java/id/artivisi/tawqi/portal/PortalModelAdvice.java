package id.artivisi.tawqi.portal;

import id.artivisi.tawqi.config.BuildVersion;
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
    private final BuildVersion build;

    public PortalModelAdvice(TawqiProperties properties, BuildVersion build) {
        this.properties = properties;
        this.build = build;
    }

    @ModelAttribute
    void common(Model model, @AuthenticationPrincipal PortalUser user, HttpServletRequest request) {
        model.addAttribute("institutionName", properties.institution().name());
        model.addAttribute("ssoName", properties.portal().sso().name());
        model.addAttribute("build", build);
        model.addAttribute("currentPath", request.getRequestURI().substring(request.getContextPath().length()));
        if (user != null) {
            model.addAttribute("userEmail", user.email());
            model.addAttribute("activeRole", user.activeRole().name());
            model.addAttribute("canSwitchRole", user.roles().size() > 1);
        }
    }
}
