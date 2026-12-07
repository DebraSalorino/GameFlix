package com.gameflix.web;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.URI;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Unit tests for {@link CorrelationHeadersInterceptor} (run 03-audit-and-correlation, AC-6;
 * SPEC-R2 section 3.2: "The frontend creates one X-Correlation-Id per browser request and sends
 * it, with X-Forwarded-For, on every call to a service").
 *
 * <p>Plain JUnit: a fake browser request is put into {@link RequestContextHolder}, and the
 * interceptor is called directly on fake outgoing requests; no server and no network.
 */
class CorrelationHeadersInterceptorTest {

    /** Stands in for the rest of the RestClient: returns an empty 200 without any network. */
    private final ClientHttpRequestExecution execution =
            (request, body) -> new MockClientHttpResponse(new byte[0], HttpStatus.OK);

    private final CorrelationHeadersInterceptor interceptor = new CorrelationHeadersInterceptor();

    /** Removes the fake browser request so it cannot leak into another test. */
    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    /**
     * Rule AC-6: every call made while serving one browser request carries both headers, and all
     * of them share one correlation id.
     * Sends: two outgoing calls during one browser request from 192.0.2.50.
     * Expects: both have the same UUID in X-Correlation-Id and X-Forwarded-For 192.0.2.50; the id
     * is also stored on the browser request under CORRELATION_ID_ATTRIBUTE.
     */
    @Test
    void twoCallsInOneBrowserRequest_shareIdAndForwardBrowserAddress() throws Exception {
        MockHttpServletRequest browserRequest = new MockHttpServletRequest("GET", "/games");
        browserRequest.setRemoteAddr("192.0.2.50");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(browserRequest));

        MockClientHttpRequest first = new MockClientHttpRequest(HttpMethod.GET, URI.create("http://catalog/api/v1/games"));
        MockClientHttpRequest second = new MockClientHttpRequest(HttpMethod.GET, URI.create("http://subscription/api/v1/plans"));
        interceptor.intercept(first, new byte[0], execution);
        interceptor.intercept(second, new byte[0], execution);

        String firstId = first.getHeaders().getFirst("X-Correlation-Id");
        String secondId = second.getHeaders().getFirst("X-Correlation-Id");
        assertNotNull(firstId);
        // UUID.fromString throws if the value is not a UUID.
        assertEquals(firstId, UUID.fromString(firstId).toString());
        assertEquals(firstId, secondId);
        assertEquals(firstId, browserRequest.getAttribute(CorrelationHeadersInterceptor.CORRELATION_ID_ATTRIBUTE));

        assertEquals("192.0.2.50", first.getHeaders().getFirst("X-Forwarded-For"));
        assertEquals("192.0.2.50", second.getHeaders().getFirst("X-Forwarded-For"));
    }

    /**
     * Rule AC-6 (no browser request, for example a background task): a call still gets an id.
     * Sends: one outgoing call with nothing in RequestContextHolder.
     * Expects: a UUID in X-Correlation-Id and no X-Forwarded-For header.
     */
    @Test
    void callWithoutBrowserRequest_getsUuidAndNoForwardedFor() throws Exception {
        RequestContextHolder.resetRequestAttributes();

        MockClientHttpRequest outgoing = new MockClientHttpRequest(HttpMethod.GET, URI.create("http://catalog/api/v1/genres"));
        interceptor.intercept(outgoing, new byte[0], execution);

        String id = outgoing.getHeaders().getFirst("X-Correlation-Id");
        assertNotNull(id);
        assertEquals(id, UUID.fromString(id).toString());
        assertFalse(outgoing.getHeaders().containsHeader("X-Forwarded-For"));
    }
}
