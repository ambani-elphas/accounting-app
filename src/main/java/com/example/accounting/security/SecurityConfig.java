package com.example.accounting.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.csrf.CsrfTokenRequestHandler;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.function.Supplier;

import static org.springframework.security.web.util.matcher.AntPathRequestMatcher.antMatcher;

/**
 * Authentication and authorization (threat model findings S-01 and E-01).
 *
 * <ul>
 *   <li>Every request needs a signed-in user. Nothing is public except the error page.</li>
 *   <li>{@code viewer} can read. {@code accountant} can also create, edit and delete.</li>
 *   <li>Sign-in is HTTP Basic, so the browser shows its own login prompt and the
 *       dashboard needs no login page (which keeps the strict CSP intact). There are no
 *       server-side sessions.</li>
 *   <li>Writes need a CSRF token. The dashboard reads it from the {@code XSRF-TOKEN}
 *       cookie and sends it back in the {@code X-XSRF-TOKEN} header.</li>
 *   <li>The H2 console only exists in the {@code dev} profile, and only an accountant can open it.</li>
 *   <li>Only an accountant can read or verify the audit trail ({@code /api/audit}).</li>
 * </ul>
 *
 * <p>Passwords come from {@code APP_SECURITY_VIEWER_PASSWORD} and
 * {@code APP_SECURITY_ACCOUNTANT_PASSWORD}. A user with no password set gets a random one
 * that is never logged, so that account cannot sign in until a password is configured.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    public static final String VIEWER = "VIEWER";
    public static final String ACCOUNTANT = "ACCOUNTANT";

    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        CookieCsrfTokenRepository csrfRepository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        csrfRepository.setCookieCustomizer(cookie -> cookie.sameSite("Strict"));

        http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(antMatcher("/error")).permitAll()
                        .requestMatchers(antMatcher("/h2-console/**")).hasRole(ACCOUNTANT)
                        // The audit trail lists who changed what; viewers only see the current figures.
                        .requestMatchers(antMatcher("/api/audit/**")).hasRole(ACCOUNTANT)
                        .requestMatchers(antMatcher(HttpMethod.GET, "/api/**")).hasAnyRole(VIEWER, ACCOUNTANT)
                        .requestMatchers(antMatcher("/api/**")).hasRole(ACCOUNTANT)
                        .anyRequest().authenticated())
                .httpBasic(Customizer.withDefaults())
                .formLogin(form -> form.disable())
                // The browser resends Basic credentials on every request, so there is no reason
                // for a server-side session or a JSESSIONID cookie (flagged by the ZAP baseline).
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(csrf -> csrf
                        .csrfTokenRepository(csrfRepository)
                        .csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler())
                        // The H2 console posts its own forms without a token. It is dev-only.
                        .ignoringRequestMatchers(antMatcher("/h2-console/**")))
                .addFilterAfter(new CsrfCookieFilter(), BasicAuthenticationFilter.class)
                // X-Frame-Options and the other browser headers come from SecurityHeadersFilter,
                // which leaves the dev-only H2 console (it uses frames) alone.
                .headers(headers -> headers.frameOptions(frame -> frame.disable()));

        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    UserDetailsService users(PasswordEncoder encoder,
                             @Value("${app.security.viewer-password:}") String viewerPassword,
                             @Value("${app.security.accountant-password:}") String accountantPassword) {
        return new InMemoryUserDetailsManager(
                User.withUsername("viewer")
                        .password(encoder.encode(passwordOrRandom("viewer", viewerPassword)))
                        .roles(VIEWER)
                        .build(),
                User.withUsername("accountant")
                        .password(encoder.encode(passwordOrRandom("accountant", accountantPassword)))
                        .roles(VIEWER, ACCOUNTANT)
                        .build());
    }

    private static String passwordOrRandom(String username, String configured) {
        if (StringUtils.hasText(configured)) {
            return configured;
        }
        log.warn("No password configured for user '{}', so it cannot sign in. Set APP_SECURITY_{}_PASSWORD to enable it.",
                username, username.toUpperCase());
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * Accepts the raw token from the X-XSRF-TOKEN header (what the dashboard sends) and the
     * BREACH-protected encoded token everywhere else. This is the single-page-app setup from
     * the Spring Security reference.
     */
    static final class SpaCsrfTokenRequestHandler extends CsrfTokenRequestAttributeHandler {

        private final CsrfTokenRequestHandler delegate = new XorCsrfTokenRequestAttributeHandler();

        @Override
        public void handle(HttpServletRequest request, HttpServletResponse response, Supplier<CsrfToken> csrfToken) {
            delegate.handle(request, response, csrfToken);
        }

        @Override
        public String resolveCsrfTokenValue(HttpServletRequest request, CsrfToken csrfToken) {
            if (StringUtils.hasText(request.getHeader(csrfToken.getHeaderName()))) {
                return super.resolveCsrfTokenValue(request, csrfToken);
            }
            return delegate.resolveCsrfTokenValue(request, csrfToken);
        }
    }

    /** Loads the deferred CSRF token on every request so the XSRF-TOKEN cookie is always set. */
    static final class CsrfCookieFilter extends OncePerRequestFilter {

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            CsrfToken csrfToken = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
            if (csrfToken != null) {
                csrfToken.getToken();
            }
            chain.doFilter(request, response);
        }
    }
}
