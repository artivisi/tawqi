package id.artivisi.tawqi.config;

import id.artivisi.tawqi.domain.ApiClient;
import id.artivisi.tawqi.service.ApiClientService;
import id.artivisi.tawqi.service.LogText;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/** Authenticates X-API-Key. A present but unknown or revoked key is rejected here with 401. */
public class ApiKeyAuthenticationFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-API-Key";
    private static final Logger log = LoggerFactory.getLogger(ApiKeyAuthenticationFilter.class);

    /** Authenticated client; scopes are loaded per request from the database. */
    public record ApiClientPrincipal(UUID id, String name) {
    }

    private final ApiClientService apiClientService;
    private final ProblemWriter problemWriter;

    public ApiKeyAuthenticationFilter(ApiClientService apiClientService, ProblemWriter problemWriter) {
        this.apiClientService = apiClientService;
        this.problemWriter = problemWriter;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String key = request.getHeader(HEADER);
        if (key != null) {
            Optional<ApiClient> client = apiClientService.authenticate(key);
            if (client.isEmpty()) {
                log.warn("Invalid or revoked API key (fingerprint {}) from {}", LogText.fingerprint(key),
                        request.getRemoteAddr());
                problemWriter.write(response, HttpServletResponse.SC_UNAUTHORIZED, "Invalid or revoked API key");
                return;
            }
            var principal = new ApiClientPrincipal(client.get().getId(), client.get().getName());
            var auth = UsernamePasswordAuthenticationToken.authenticated(principal, null,
                    List.of(new SimpleGrantedAuthority("ROLE_API_CLIENT")));
            SecurityContextHolder.getContext().setAuthentication(auth);
        }
        chain.doFilter(request, response);
    }
}
