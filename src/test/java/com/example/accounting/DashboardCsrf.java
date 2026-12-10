package com.example.accounting;

import jakarta.servlet.http.Cookie;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Sends a CSRF token the way the dashboard does: the {@code XSRF-TOKEN} cookie value,
 * copied unchanged into the {@code X-XSRF-TOKEN} header.
 *
 * <p>Spring Security's {@code csrf()} test helper sends the encoded (BREACH-masked) token
 * instead, which this app's single-page-app setup does not accept in a header.
 */
final class DashboardCsrf {

    static final String TOKEN = "test-csrf-token";

    private DashboardCsrf() {
    }

    static RequestPostProcessor token() {
        return request -> {
            request.setCookies(new Cookie("XSRF-TOKEN", TOKEN));
            request.addHeader("X-XSRF-TOKEN", TOKEN);
            return request;
        };
    }
}
