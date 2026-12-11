package com.example.accounting.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Adds browser security headers to every response.
 *
 * <p>The Content-Security-Policy only allows scripts, styles and requests from this
 * origin and blocks inline scripts, so an XSS payload that slips into the page cannot
 * run (threat model finding X-01). The dashboard uses no inline scripts, inline event
 * handlers or inline styles, which is what makes this strict policy possible.
 *
 * <p>Permissions-Policy and the cross-origin isolation headers close the gaps reported by
 * the OWASP ZAP baseline scan (#15, see docs/security-ci.md).
 *
 * <p>The H2 web console is excluded because it needs frames and inline scripts. It is a
 * separate finding (E-01) and will be limited to the dev profile with Spring Security (#13).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SecurityHeadersFilter extends OncePerRequestFilter {

    public static final String CONTENT_SECURITY_POLICY = String.join("; ",
            "default-src 'self'",
            "script-src 'self'",
            "style-src 'self'",
            "img-src 'self' data:",
            "connect-src 'self'",
            "object-src 'none'",
            "base-uri 'none'",
            "form-action 'self'",
            "frame-ancestors 'none'");

    /** The dashboard needs no powerful browser features, so all of them are switched off. */
    public static final String PERMISSIONS_POLICY = String.join(", ",
            "camera=()",
            "microphone=()",
            "geolocation=()",
            "payment=()",
            "usb=()",
            "fullscreen=()");

    private static final String H2_CONSOLE_PATH = "/h2-console";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("Permissions-Policy", PERMISSIONS_POLICY);

        if (!request.getRequestURI().startsWith(request.getContextPath() + H2_CONSOLE_PATH)) {
            response.setHeader("Content-Security-Policy", CONTENT_SECURITY_POLICY);
            response.setHeader("X-Frame-Options", "DENY");
            // Cross-origin isolation (ZAP rule 90004). Every resource is served from this
            // origin, so require-corp breaks nothing.
            response.setHeader("Cross-Origin-Opener-Policy", "same-origin");
            response.setHeader("Cross-Origin-Embedder-Policy", "require-corp");
            response.setHeader("Cross-Origin-Resource-Policy", "same-origin");
        }

        chain.doFilter(request, response);
    }
}
