package id.artivisi.tawqi.portal;

import id.artivisi.tawqi.service.PortalAccountService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Optional;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Component;

/**
 * The signed-in {@link PortalUser} held in the HTTP session. Roles are read at login; an admin
 * appointed to a position (or one whose position ended) during the session gets the roles the
 * account holds now through {@link #refresh}.
 */
@Component
public class PortalSession {

    private final SecurityContextRepository contextRepository = new HttpSessionSecurityContextRepository();
    private final PortalAccountService accountService;

    public PortalSession(PortalAccountService accountService) {
        this.accountService = accountService;
    }

    /**
     * Re-reads the account's roles and, when they differ from the session's, replaces the
     * session's login. Empty when the account no longer holds any role.
     */
    public Optional<PortalUser> refresh(PortalUser user, HttpServletRequest request, HttpServletResponse response) {
        boolean signer = accountService.holdsPosition(user.accountId());
        boolean admin = accountService.isAdmin(user.accountId());
        if (!signer && !admin) {
            return Optional.empty();
        }
        PortalUser current = user.withRoles(signer, admin);
        if (!current.roles().equals(user.roles()) || current.activeRole() != user.activeRole()) {
            replace(current, request, response);
        }
        return Optional.of(current);
    }

    /** Replaces the session's login with {@code user} (same Google sign-in, other roles or active role). */
    public void replace(PortalUser user, HttpServletRequest request, HttpServletResponse response) {
        if (!(SecurityContextHolder.getContext().getAuthentication() instanceof OAuth2AuthenticationToken current)) {
            throw new AccessDeniedException(user.email() + " is not signed in with Google");
        }
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new OAuth2AuthenticationToken(user, user.getAuthorities(),
                current.getAuthorizedClientRegistrationId()));
        SecurityContextHolder.setContext(context);
        contextRepository.saveContext(context, request, response);
    }
}
