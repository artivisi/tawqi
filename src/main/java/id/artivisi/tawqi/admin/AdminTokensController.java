package id.artivisi.tawqi.admin;

import id.artivisi.tawqi.config.TawqiProperties;
import id.artivisi.tawqi.portal.PortalUser;
import id.artivisi.tawqi.service.AdminApiTokenService;
import id.artivisi.tawqi.service.AdminApiTokenService.IssuedToken;
import id.artivisi.tawqi.service.Exceptions.InvalidRequestException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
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

/** Admin API tokens: issued by an admin for themself, revocable by any admin. */
@Controller
public class AdminTokensController {

    private static final String PAGE = "/admin/token-api";

    private final AdminApiTokenService tokenService;
    private final TawqiProperties properties;

    public AdminTokensController(AdminApiTokenService tokenService, TawqiProperties properties) {
        this.tokenService = tokenService;
        this.properties = properties;
    }

    @GetMapping(PAGE)
    public String tokens(Model model) {
        model.addAttribute("tokens", tokenService.tokens());
        model.addAttribute("maxHours", properties.portal().adminTokenMaxHours());
        return "admin/token-api";
    }

    @PostMapping(PAGE)
    public String issue(@RequestParam(name = "label", required = false) String label,
                        @RequestParam(name = "hours", required = false) Integer hours,
                        @AuthenticationPrincipal PortalUser user, HttpServletRequest request,
                        HttpServletResponse response, Model model, RedirectAttributes redirect) {
        IssuedToken issued;
        try {
            issued = tokenService.issue(user.accountId(), label, hours, Actor.ip(request));
        } catch (InvalidRequestException e) {
            redirect.addFlashAttribute(Actor.ERROR, e.getMessage());
            return "redirect:" + PAGE;
        }
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        model.addAttribute("label", issued.token().getLabel());
        model.addAttribute("expiresAt", issued.token().getExpiresAt());
        model.addAttribute("token", issued.value());
        model.addAttribute("baseUrl", "https://" + properties.hosts().sign() + "/api/v1/admin/");
        return "admin/token-api-baru";
    }

    @PostMapping(PAGE + "/{id}/cabut")
    public String revoke(@PathVariable UUID id, @AuthenticationPrincipal PortalUser user, HttpServletRequest request,
                         RedirectAttributes redirect) {
        return Actor.change(redirect, PAGE, "Token dicabut.",
                () -> tokenService.revoke(id, Actor.email(user), Actor.ip(request)));
    }
}
