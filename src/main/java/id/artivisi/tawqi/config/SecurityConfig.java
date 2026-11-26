package id.artivisi.tawqi.config;

import id.artivisi.tawqi.service.ApiClientService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;

@Configuration
public class SecurityConfig {

    /** Host routing runs before Spring Security, so a wrong host never reaches authentication. */
    @Bean
    public FilterRegistrationBean<HostRoutingFilter> hostRoutingFilter(TawqiProperties properties) {
        var registration = new FilterRegistrationBean<>(new HostRoutingFilter(properties));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return registration;
    }

    @Bean
    @Order(1)
    public SecurityFilterChain apiFilterChain(HttpSecurity http, ApiClientService apiClientService,
                                              ProblemWriter problemWriter) throws Exception {
        http.securityMatcher("/api/v1/**")
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/v1/verify/**").permitAll()
                        .anyRequest().hasRole("API_CLIENT"))
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new ApiKeyAuthenticationFilter(apiClientService, problemWriter),
                        AnonymousAuthenticationFilter.class)
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> problemWriter.write(res,
                                HttpServletResponse.SC_UNAUTHORIZED, "Missing X-API-Key header"))
                        .accessDeniedHandler((req, res, ex) -> problemWriter.write(res,
                                HttpServletResponse.SC_FORBIDDEN, "Not permitted")));
        return http.build();
    }

    /** Portal, admin and public pages. Login for the sign host is added with the portal. */
    @Bean
    @Order(2)
    public SecurityFilterChain webFilterChain(HttpSecurity http) throws Exception {
        http.authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        return http.build();
    }
}
