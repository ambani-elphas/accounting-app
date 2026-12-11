package com.example.accounting;

import com.example.accounting.security.SecurityConfig;
import com.example.accounting.security.SecurityHeadersFilter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Regression tests for threat model finding X-01 (stored XSS in the dashboard).
 */
@SpringBootTest
@AutoConfigureMockMvc
class XssProtectionTest {

    private static final String PAYLOAD = "<img src=x onerror=alert(document.domain)>";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private SecurityHeadersFilter securityHeadersFilter;

    private MockMvc mockMvc;

    /**
     * Every request runs as a signed-in accountant with a valid CSRF token, behind the app's own
     * SecurityHeadersFilter as in production. SecurityTest covers the security rules themselves.
     */
    @BeforeEach
    void signInAsAccountant() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(securityHeadersFilter)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .with(user("accountant").roles(SecurityConfig.VIEWER, SecurityConfig.ACCOUNTANT))
                        .with(DashboardCsrf.token()))
                .build();
    }

    @Test
    void dashboardIsServedWithStrictContentSecurityPolicy() throws Exception {
        mockMvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Security-Policy", containsString("script-src 'self'")))
                .andExpect(header().string("Content-Security-Policy", containsString("object-src 'none'")))
                .andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors 'none'")))
                .andExpect(header().string("Content-Security-Policy", not(containsString("unsafe-inline"))))
                .andExpect(header().string("Content-Security-Policy", not(containsString("unsafe-eval"))))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"));
    }

    @Test
    void apiResponsesCarrySecurityHeaders() throws Exception {
        mockMvc.perform(get("/api/transactions"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Security-Policy", SecurityHeadersFilter.CONTENT_SECURITY_POLICY))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"));
    }

    @Test
    void dashboardIsCrossOriginIsolatedAndHasNoPowerfulFeatures() throws Exception {
        // Headers the OWASP ZAP baseline scan asked for (rules 10063 and 90004).
        mockMvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andExpect(header().string("Permissions-Policy", SecurityHeadersFilter.PERMISSIONS_POLICY))
                .andExpect(header().string("Permissions-Policy", containsString("camera=()")))
                .andExpect(header().string("Cross-Origin-Opener-Policy", "same-origin"))
                .andExpect(header().string("Cross-Origin-Embedder-Policy", "require-corp"))
                .andExpect(header().string("Cross-Origin-Resource-Policy", "same-origin"));
    }

    @Test
    void apiReturnsMarkupAsJsonDataNotHtml() throws Exception {
        // The API stores the payload as plain data; the browser must treat it as text.
        mockMvc.perform(post("/api/transactions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"description":"%s","category":"Food","amount":5.00,"type":"EXPENSE"}
                                """.formatted(PAYLOAD)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Content-Type", containsString("application/json")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(jsonPath("$.description").value(PAYLOAD));
    }

    @Test
    void dashboardScriptNeverAssignsHtmlFromData() throws IOException {
        String appJs = readStatic("static/app.js");

        // innerHTML/outerHTML/insertAdjacentHTML/document.write turn strings into markup.
        // Clearing with innerHTML = '' would be safe, but replaceChildren() keeps the rule simple: no HTML sinks at all.
        Pattern htmlSinks = Pattern.compile("\\.(innerHTML|outerHTML)\\s*=|insertAdjacentHTML|document\\.write");
        assertThat(htmlSinks.matcher(appJs).find())
                .as("app.js must build the DOM with textContent, not HTML strings")
                .isFalse();
    }

    @Test
    void dashboardHtmlHasNoInlineScriptsOrHandlers() throws IOException {
        String html = readStatic("static/index.html");

        assertThat(Pattern.compile("<script(?![^>]*\\bsrc=)[^>]*>", Pattern.CASE_INSENSITIVE).matcher(html).find())
                .as("inline <script> blocks would be blocked by the CSP")
                .isFalse();
        assertThat(Pattern.compile("\\son[a-z]+\\s*=", Pattern.CASE_INSENSITIVE).matcher(html).find())
                .as("inline event handlers (onclick=...) would be blocked by the CSP")
                .isFalse();
        assertThat(Pattern.compile("\\sstyle\\s*=", Pattern.CASE_INSENSITIVE).matcher(html).find())
                .as("inline style attributes would be blocked by style-src 'self'")
                .isFalse();
    }

    private static String readStatic(String path) throws IOException {
        return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
    }
}
