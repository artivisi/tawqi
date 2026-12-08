package id.artivisi.tawqi.portal;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.AccessDeniedHandlerImpl;
import org.springframework.security.web.csrf.CsrfException;

/**
 * A portal page refused for lack of the active role: the session's roles are read again (the
 * person may have been appointed or made admin since login), then {@link AccessDeniedController}
 * explains which role the page needs and offers the switch. CSRF failures keep the plain 403.
 */
public class PortalAccessDeniedHandler implements AccessDeniedHandler {

    private final PortalSession portalSession;
    private final AccessDeniedHandlerImpl rolePage = new AccessDeniedHandlerImpl();
    private final AccessDeniedHandlerImpl plain = new AccessDeniedHandlerImpl();

    public PortalAccessDeniedHandler(PortalSession portalSession) {
        this.portalSession = portalSession;
        rolePage.setErrorPage(AccessDeniedController.PATH);
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException e)
            throws IOException, ServletException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (e instanceof CsrfException || authentication == null
                || !(authentication.getPrincipal() instanceof PortalUser user)) {
            plain.handle(request, response, e);
            return;
        }
        portalSession.refresh(user, request, response);
        rolePage.handle(request, response, e);
    }
}
