package com.example.accounting;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks cookies on a real embedded Tomcat. MockMvc does not write cookie attributes
 * such as SameSite, so {@link SecurityTest} cannot check them.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "app.security.viewer-password=viewer-test-only")
class CsrfCookieOverHttpTest {

    @Autowired
    private TestRestTemplate rest;

    @Test
    void csrfCookieIsSameSiteStrictAndReadableByTheDashboard() {
        ResponseEntity<String> response = rest.withBasicAuth("viewer", "viewer-test-only")
                .getForEntity("/index.html", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<String> cookies = response.getHeaders().getOrEmpty(HttpHeaders.SET_COOKIE);
        assertThat(cookies)
                .filteredOn(cookie -> cookie.startsWith("XSRF-TOKEN="))
                .singleElement()
                .satisfies(cookie -> {
                    assertThat(cookie).containsIgnoringCase("SameSite=Strict");
                    // The dashboard's JavaScript has to read it, so it must not be HttpOnly.
                    assertThat(cookie).doesNotContainIgnoringCase("HttpOnly");
                });
    }

    @Test
    void noSessionCookieIsCreatedSignedInOrNot() {
        ResponseEntity<String> anonymous = rest.getForEntity("/api/transactions", String.class);
        ResponseEntity<String> signedIn = rest.withBasicAuth("viewer", "viewer-test-only")
                .getForEntity("/api/transactions", String.class);

        assertThat(anonymous.getHeaders().getOrEmpty(HttpHeaders.SET_COOKIE)).noneMatch(c -> c.startsWith("JSESSIONID="));
        assertThat(signedIn.getHeaders().getOrEmpty(HttpHeaders.SET_COOKIE)).noneMatch(c -> c.startsWith("JSESSIONID="));
    }

    @Test
    void anonymousRequestGetsBasicChallengeOverHttp() {
        ResponseEntity<String> response = rest.getForEntity("/api/transactions", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).startsWith("Basic");
    }
}
