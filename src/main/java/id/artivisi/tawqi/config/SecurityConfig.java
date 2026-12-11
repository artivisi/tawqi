package id.artivisi.tawqi.config;

import id.artivisi.tawqi.portal.AccessDeniedController;
import id.artivisi.tawqi.portal.PortalAccessDeniedHandler;
import id.artivisi.tawqi.portal.PortalOidcUserService;
import id.artivisi.tawqi.portal.PortalSession;
import id.artivisi.tawqi.portal.PortalUser;
import id.artivisi.tawqi.service.AdminApiTokenService;
import id.artivisi.tawqi.service.ApiClientService;
import org.springframework.http.HttpMethod;
import id.artivisi.tawqi.service.PortalAccountService;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;

// Not loaded in a non-web run (provision profile): there are no requests to secure.
@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class SecurityConfig {

    /** Host routing runs before Spring Security, so a wrong host never reaches authentication. */
    @Bean
    public FilterRegistrationBean<HostRoutingFilter> hostRoutingFilter(TawqiProperties properties) {
        var registration = new FilterRegistrationBean<>(new HostRoutingFilter(properties));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return registration;
    }

    /**
     * Actuator (health, info): open, no session. In production it listens on a separate
     * loopback-only port (application-prod.yml), where deploy.yml checks liveness and readiness;
     * without this chain the portal's login redirect would answer those checks.
     */
    @Bean
    @Order(0)
    public SecurityFilterChain managementFilterChain(HttpSecurity http) throws Exception {
        http.securityMatcher(EndpointRequest.toAnyEndpoint())
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(c -> c.disable());
        return http.build();
    }

    /**
     * Admin API ({@code /api/v1/admin/**}): personal admin tokens only, never application API
     * keys. Ahead of the application API chain, which matches {@code /api/v1/**}.
     */
    @Bean
    @Order(1)
    public SecurityFilterChain adminApiFilterChain(HttpSecurity http, AdminApiTokenService adminApiTokenService,
                                                   ApiClientService apiClientService,
                                                   ProblemWriter problemWriter) throws Exception {
        http.securityMatcher("/api/v1/admin/**")
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/api/v1/admin/positions", "/api/v1/admin/holders/*",
                                "/api/v1/admin/manual-overrides")
                        .hasAnyAuthority(AdminTokenAuthenticationFilter.ROLE,
                                AdminTokenAuthenticationFilter.APPLICATION_ROLE)
                        .requestMatchers(HttpMethod.POST, "/api/v1/admin/appointments",
                                "/api/v1/admin/appointments/check", "/api/v1/admin/holders/*/end",
                                "/api/v1/admin/holders/*/identifiers")
                        .hasAnyAuthority(AdminTokenAuthenticationFilter.ROLE,
                                AdminTokenAuthenticationFilter.APPLICATION_ROLE)
                        .anyRequest().hasAuthority(AdminTokenAuthenticationFilter.ROLE))
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(h -> h.contentSecurityPolicy(csp -> csp.policyDirectives(
                        "default-src 'none'; frame-ancestors 'none'")))
                .addFilterBefore(new AdminTokenAuthenticationFilter(adminApiTokenService, apiClientService, problemWriter),
                        AnonymousAuthenticationFilter.class)
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> problemWriter.write(res,
                                HttpServletResponse.SC_UNAUTHORIZED,
                                "Missing admin token: Authorization: Bearer tqa_..."))
                        .accessDeniedHandler((req, res, ex) -> problemWriter.write(res,
                                HttpServletResponse.SC_FORBIDDEN, "Not permitted")));
        return http.build();
    }

    @Bean
    @Order(2)
    public SecurityFilterChain apiFilterChain(HttpSecurity http, ApiClientService apiClientService,
                                              ProblemWriter problemWriter) throws Exception {
        http.securityMatcher("/api/v1/**")
                .authorizeHttpRequests(auth -> auth
                        .anyRequest().hasRole("API_CLIENT"))
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(h -> h.contentSecurityPolicy(csp -> csp.policyDirectives(
                        "default-src 'none'; frame-ancestors 'none'")))
                .addFilterBefore(new ApiKeyAuthenticationFilter(apiClientService, problemWriter),
                        AnonymousAuthenticationFilter.class)
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> problemWriter.write(res,
                                HttpServletResponse.SC_UNAUTHORIZED, "Missing X-API-Key header"))
                        .accessDeniedHandler((req, res, ex) -> problemWriter.write(res,
                                HttpServletResponse.SC_FORBIDDEN, "Not permitted")));
        return http.build();
    }

    /**
     * Signer portal and admin pages (sign host) and public pages (verify host; HostRoutingFilter
     * keeps each host to its own paths). Portal pages need a Google login admitted by
     * {@link PortalOidcUserService}: /admin/** the admin role, other pages a position, each as
     * the session's active role (a person with both switches at /peran); public
     * pages and static assets are open. Pages carry no
     * JavaScript; the CSP allows none.
     */
    @Bean
    @Order(3)
    public SecurityFilterChain webFilterChain(HttpSecurity http, PortalAccountService portalAccountService,
                                              PortalSession portalSession, TawqiProperties properties)
            throws Exception {
        List<String> open = new ArrayList<>(List.of("/error", "/masuk"));
        for (String p : concat(HostRoutingFilter.PUBLIC_PREFIXES, HostRoutingFilter.SHARED_PREFIXES)) {
            open.add(p.endsWith("/") ? p + "**" : p);
        }
        http.authorizeHttpRequests(auth -> auth
                        .requestMatchers(open.toArray(String[]::new)).permitAll()
                        .requestMatchers("/admin", "/admin/**").hasAuthority(PortalUser.ADMIN_ROLE)
                        .requestMatchers("/", "/peran", AccessDeniedController.PATH).authenticated()
                        .anyRequest().hasAuthority(PortalUser.ROLE))
                .oauth2Login(o -> o
                        .loginPage("/masuk")
                        .userInfoEndpoint(u -> u.oidcUserService(new PortalOidcUserService(portalAccountService,
                                properties.portal().sso())))
                        .failureHandler((req, res, ex) -> {
                            String code = ex instanceof OAuth2AuthenticationException oae
                                    ? oae.getError().getErrorCode() : "LOGIN_FAILED";
                            res.sendRedirect(req.getContextPath() + "/masuk?ditolak="
                                    + URLEncoder.encode(code, StandardCharsets.UTF_8));
                        }))
                .exceptionHandling(e -> e.accessDeniedHandler(new PortalAccessDeniedHandler(portalSession)))
                .logout(l -> l
                        .logoutUrl("/keluar")
                        .logoutSuccessUrl("/masuk?keluar"))
                .headers(h -> h
                        .contentSecurityPolicy(csp -> csp.policyDirectives(
                                "default-src 'none'; style-src 'self'; img-src 'self' data:; font-src 'self'; "
                                        + "form-action 'self'; frame-ancestors 'none'; base-uri 'none'"))
                        .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER)));
        return http.build();
    }

    private static List<String> concat(List<String> a, List<String> b) {
        List<String> all = new ArrayList<>(a);
        all.addAll(b);
        return all;
    }
}
