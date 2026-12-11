package id.artivisi.tawqi.config;

import id.artivisi.tawqi.domain.ApiClient;
import id.artivisi.tawqi.service.AdminApiTokenService.AdminApiPrincipal;
import id.artivisi.tawqi.service.ApiClientService;
import id.artivisi.tawqi.service.AdminApiTokenService;
import id.artivisi.tawqi.service.LogText;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authenticates {@code Authorization: Bearer tqa_...} on {@code /api/v1/admin/**}. A present but
 * unknown, expired or revoked token, or one whose owner is no longer an admin, is rejected here
 * with 401.
 */
public class AdminTokenAuthenticationFilter extends OncePerRequestFilter {

    public static final String ROLE = "ROLE_ADMIN_API";
    /** An application credential: the holder endpoints only. */
    public static final String APPLICATION_ROLE = "ROLE_HOLDER_ADMIN_API";
    private static final String BEARER = "Bearer ";
    private static final Logger log = LoggerFactory.getLogger(AdminTokenAuthenticationFilter.class);

    private final AdminApiTokenService tokenService;
    private final ApiClientService apiClientService;
    private final ProblemWriter problemWriter;

    public AdminTokenAuthenticationFilter(AdminApiTokenService tokenService, ApiClientService apiClientService,
                                          ProblemWriter problemWriter) {
        this.tokenService = tokenService;
        this.apiClientService = apiClientService;
        this.problemWriter = problemWriter;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith(BEARER)) {
            String token = header.substring(BEARER.length()).trim();
            Optional<AdminApiPrincipal> principal = token.startsWith(AdminApiTokenService.TOKEN_MARKER)
                    ? tokenService.authenticate(token)
                    : apiClientService.authenticate(token).filter(ApiClient::isHolderAdmin)
                            .map(c -> new AdminApiPrincipal("ApiClient", c.getId(), "client:" + c.getName(), true));
            if (principal.isEmpty()) {
                log.warn("Invalid, expired or revoked admin credential (fingerprint {}) from {}",
                        LogText.fingerprint(token), request.getRemoteAddr());
                problemWriter.write(response, HttpServletResponse.SC_UNAUTHORIZED,
                        "Invalid, expired or revoked admin credential, an owner who is no longer an admin, "
                                + "or an application without holder-admin");
                return;
            }
            var auth = UsernamePasswordAuthenticationToken.authenticated(principal.get(), null,
                    List.of(new SimpleGrantedAuthority(principal.get().application() ? APPLICATION_ROLE : ROLE)));
            SecurityContextHolder.getContext().setAuthentication(auth);
        }
        chain.doFilter(request, response);
    }
}
