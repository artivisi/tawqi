package id.artivisi.tawqi.config;

import id.artivisi.tawqi.service.LogText;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Routes by Host (docs/deployment.md, "Hostnames"). The verify host serves only public
 * verification paths and redirects its root to {@code /verify}; the sign host serves everything
 * else; any other host is rejected with 421 and logged. Wrong path for a known host is 404.
 */
public class HostRoutingFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(HostRoutingFilter.class);

    /** Paths served by the verify host only. */
    static final List<String> PUBLIC_PREFIXES = List.of("/d/", "/verify", "/crl", "/ca.pem");
    /** Static assets served on both hosts. */
    static final List<String> SHARED_PREFIXES = List.of("/css/", "/fonts/", "/img/", "/brand/", "/vendor/", "/favicon.ico");

    private final String signHost;
    private final String verifyHost;

    public HostRoutingFilter(TawqiProperties properties) {
        this.signHost = properties.hosts().sign();
        this.verifyHost = properties.hosts().verify();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String host = request.getServerName();
        String path = request.getRequestURI().substring(request.getContextPath().length());

        if (matches(path, SHARED_PREFIXES)) {
            chain.doFilter(request, response);
        } else if (verifyHost.equalsIgnoreCase(host)) {
            if (path.isEmpty() || path.equals("/")) {
                // The bare verify host is the address people type: send it to the upload check.
                response.sendRedirect(request.getContextPath() + "/verify");
            } else if (matches(path, PUBLIC_PREFIXES)) {
                chain.doFilter(request, response);
            } else {
                response.sendError(HttpServletResponse.SC_NOT_FOUND);
            }
        } else if (signHost.equalsIgnoreCase(host)) {
            if (matches(path, PUBLIC_PREFIXES)) {
                response.sendError(HttpServletResponse.SC_NOT_FOUND);
            } else {
                chain.doFilter(request, response);
            }
        } else {
            log.warn("Rejected request for unknown host '{}' {} {} from {}", LogText.clean(host),
                    LogText.clean(request.getMethod()), LogText.clean(path), request.getRemoteAddr());
            response.sendError(421, "Unknown host");
        }
    }

    private static boolean matches(String path, List<String> prefixes) {
        for (String p : prefixes) {
            if (p.endsWith("/") ? path.startsWith(p) : (path.equals(p) || path.startsWith(p + "/"))) {
                return true;
            }
        }
        return false;
    }
}
