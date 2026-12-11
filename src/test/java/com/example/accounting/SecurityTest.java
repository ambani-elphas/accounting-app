package com.example.accounting;

import com.example.accounting.security.SecurityConfig;
import com.example.accounting.security.SecurityHeadersFilter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Regression tests for threat model findings S-01 (no authentication) and E-01 (H2 console).
 */
@SpringBootTest(properties = {
        "app.security.viewer-password=viewer-test-only",
        "app.security.accountant-password=accountant-test-only"
})
class SecurityTest {

    private static final String NEW_TRANSACTION = """
            {"description":"Hosting","category":"Operations","amount":20.00,"type":"EXPENSE"}
            """;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private SecurityHeadersFilter securityHeadersFilter;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(securityHeadersFilter)
                .apply(springSecurity())
                .build();
    }

    private static MockHttpServletRequestBuilder createTransaction() {
        return post("/api/transactions").contentType(MediaType.APPLICATION_JSON).content(NEW_TRANSACTION);
    }

    // --- S-01: nobody gets in without signing in ---

    @Test
    void apiRejectsAnonymousRequestsWithBasicChallenge() throws Exception {
        mockMvc.perform(get("/api/transactions"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", containsString("Basic")));
    }

    @Test
    void anonymousCannotCreateOrDelete() throws Exception {
        mockMvc.perform(createTransaction().with(DashboardCsrf.token())).andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/transactions/00000000-0000-0000-0000-000000000000").with(DashboardCsrf.token()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void dashboardRequiresSignIn() throws Exception {
        mockMvc.perform(get("/index.html")).andExpect(status().isUnauthorized());
    }

    @Test
    void wrongPasswordIsRejected() throws Exception {
        mockMvc.perform(get("/api/transactions").with(httpBasic("accountant", "wrong-password")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void configuredPasswordSignsIn() throws Exception {
        mockMvc.perform(get("/api/transactions").with(httpBasic("viewer", "viewer-test-only")))
                .andExpect(status().isOk());
    }

    // --- roles: viewer reads, accountant writes ---

    @Test
    void viewerCanReadButNotWrite() throws Exception {
        mockMvc.perform(get("/api/transactions/summary").with(user("viewer").roles(SecurityConfig.VIEWER)))
                .andExpect(status().isOk());
        mockMvc.perform(createTransaction().with(user("viewer").roles(SecurityConfig.VIEWER)).with(DashboardCsrf.token()))
                .andExpect(status().isForbidden());
    }

    @Test
    void accountantCanWriteWithCsrfToken() throws Exception {
        mockMvc.perform(createTransaction()
                        .with(httpBasic("accountant", "accountant-test-only"))
                        .with(DashboardCsrf.token()))
                .andExpect(status().isCreated());
    }

    // --- CSRF: writes need the token the dashboard reads from the cookie ---

    @Test
    void writeWithoutCsrfTokenIsRejected() throws Exception {
        mockMvc.perform(createTransaction().with(httpBasic("accountant", "accountant-test-only")))
                .andExpect(status().isForbidden());
    }

    @Test
    void headerThatDoesNotMatchTheCookieIsRejected() throws Exception {
        mockMvc.perform(createTransaction()
                        .with(httpBasic("accountant", "accountant-test-only"))
                        .cookie(new jakarta.servlet.http.Cookie("XSRF-TOKEN", "the-real-token"))
                        .header("X-XSRF-TOKEN", "a-forged-token"))
                .andExpect(status().isForbidden());
    }

    @Test
    void signedInResponsesSetTheCsrfCookieForTheDashboard() throws Exception {
        mockMvc.perform(get("/index.html").with(httpBasic("viewer", "viewer-test-only")))
                .andExpect(status().isOk())
                // SameSite is checked over real HTTP in CsrfCookieOverHttpTest: MockMvc drops it.
                .andExpect(header().string("Set-Cookie", containsString("XSRF-TOKEN=")))
                .andExpect(header().string("Set-Cookie", not(containsString("HttpOnly"))));
    }

    // --- E-01: the H2 console is not there outside the dev profile ---

    @Test
    void h2ConsoleIsOffByDefault() throws Exception {
        mockMvc.perform(get("/h2-console").with(httpBasic("accountant", "accountant-test-only")))
                .andExpect(status().isNotFound());
    }

    @Test
    void viewerCannotReachTheH2ConsolePath() throws Exception {
        mockMvc.perform(get("/h2-console").with(httpBasic("viewer", "viewer-test-only")))
                .andExpect(status().isForbidden());
    }
}
