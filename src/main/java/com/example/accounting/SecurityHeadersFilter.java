package com.example.accounting;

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
 * <p>The H2 web console is excluded because it needs frames and inline scripts. It is a
 * separate finding (E-01) and will be limited to the dev profile with Spring Security (#13).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SecurityHeadersFilter extends OncePerRequestFilter {

    static final String CONTENT_SECURITY_POLICY = String.join("; ",
            "default-src 'self'",
            "script-src 'self'",
            "style-src 'self'",
            "img-src 'self' data:",
            "connect-src 'self'",
            "object-src 'none'",
            "base-uri 'none'",
            "form-action 'self'",
            "frame-ancestors 'none'");

    private static final String H2_CONSOLE_PATH = "/h2-console";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("Referrer-Policy", "no-referrer");

        if (!request.getRequestURI().startsWith(request.getContextPath() + H2_CONSOLE_PATH)) {
            response.setHeader("Content-Security-Policy", CONTENT_SECURITY_POLICY);
            response.setHeader("X-Frame-Options", "DENY");
        }

        chain.doFilter(request, response);
    }
}
