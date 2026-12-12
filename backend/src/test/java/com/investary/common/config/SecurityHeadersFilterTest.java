package com.investary.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class SecurityHeadersFilterTest {

    private final SecurityHeadersFilter filter = new SecurityHeadersFilter();

    private MockHttpServletResponse run(String method, String path) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest(method, path), response, new MockFilterChain());
        return response;
    }

    @Test
    void addsBaselineHeadersToApiResponses() throws Exception {
        MockHttpServletResponse response = run("GET", "/api/v1/documents");

        assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(response.getHeader("Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(response.getHeader("X-Frame-Options")).isEqualTo("DENY");
        assertThat(response.getHeader("Content-Security-Policy")).isEqualTo("frame-ancestors 'none'");
    }

    @Test
    void doesNotDenyFramingForTheSandboxedEmailHtmlPreview() throws Exception {
        MockHttpServletResponse response = run("GET", "/api/v1/emails/123/html");

        assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(response.getHeader("X-Frame-Options")).isNull();
        // The handler sets its own frame-ancestors 'self' CSP; this filter must not add a frame-ancestors 'none' one.
        assertThat(response.getHeader("Content-Security-Policy")).isNull();
    }

    @Test
    void neverOverwritesHeadersSetByTheHandler() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.setHeader("Content-Security-Policy", "default-src 'none'");
        filter.doFilter(new MockHttpServletRequest("GET", "/api/v1/documents"), response, new MockFilterChain());

        assertThat(response.getHeader("Content-Security-Policy")).isEqualTo("default-src 'none'");
    }

    @Test
    void ignoresNonApiPaths() throws Exception {
        assertThat(run("GET", "/actuator/health").getHeader("X-Content-Type-Options")).isNull();
    }
}
