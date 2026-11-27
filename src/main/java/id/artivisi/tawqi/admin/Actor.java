package id.artivisi.tawqi.admin;

import id.artivisi.tawqi.portal.PortalUser;
import id.artivisi.tawqi.service.Exceptions.ConflictException;
import id.artivisi.tawqi.service.Exceptions.InvalidRequestException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Helpers shared by the admin controllers. */
final class Actor {

    /** Flash attributes read by the admin layout. */
    static final String DONE = "done";
    static final String ERROR = "error";

    private Actor() {
    }

    static String ip(HttpServletRequest request) {
        return request.getRemoteAddr();
    }

    static String email(PortalUser user) {
        return user.email();
    }

    static Set<String> set(List<String> values) {
        return values == null ? Set.of() : new TreeSet<>(values);
    }

    /**
     * Runs a change and redirects to {@code target}; a refused change (invalid input or a state
     * conflict) is shown on the target page instead of an error page.
     */
    static String change(RedirectAttributes redirect, String target, String doneMessage, Runnable action) {
        try {
            action.run();
            redirect.addFlashAttribute(DONE, doneMessage);
        } catch (InvalidRequestException | ConflictException | IllegalArgumentException e) {
            redirect.addFlashAttribute(ERROR, e.getMessage());
        }
        return "redirect:" + target;
    }
}
