package com.gameflix.catalog;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Unit tests for {@link CorrelationIdFilter} (run 03-audit-and-correlation, AC-5; SPEC-R2
 * section 3.2: "A service that receives no correlation id makes one").
 *
 * <p>Where it sits: plain JUnit. The filter runs on a fake request and response, and a
 * {@link MockFilterChain} stands in for the rest of the application.
 */
class CorrelationIdFilterTest {

    private static final String HEADER = "X-Correlation-Id";

    /**
     * Runs the filter once on the given request.
     *
     * @param request the fake incoming request
     * @return the response the filter wrote its header to
     * @throws Exception if the filter throws
     */
    private MockHttpServletResponse runFilter(MockHttpServletRequest request) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        new CorrelationIdFilter().doFilter(request, response, chain);

        // The filter must pass the request on to the rest of the application.
        assertNotNull(chain.getRequest(), "the filter did not call the chain");
        return response;
    }

    /**
     * Rule AC-5: a well-formed incoming id is kept.
     * Sends: X-Correlation-Id: abc-123.
     * Expects: the request attribute and the response header are both "abc-123".
     */
    @Test
    void validIncomingId_isKeptAndEchoed() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/genres");
        request.addHeader(HEADER, "abc-123");

        MockHttpServletResponse response = runFilter(request);

        assertEquals("abc-123", request.getAttribute(CorrelationIdFilter.CORRELATION_ID_ATTRIBUTE));
        assertEquals("abc-123", response.getHeader(HEADER));
    }

    /**
     * Rule AC-5: a malformed id (spaces, a newline, markup) is not trusted.
     * Sends: X-Correlation-Id: "bad id\n<script>".
     * Expects: a new UUID in the attribute, echoed in the response header.
     */
    @Test
    void invalidIncomingId_isReplacedByUuid() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/genres");
        request.addHeader(HEADER, "bad id\n<script>");

        MockHttpServletResponse response = runFilter(request);

        String id = (String) request.getAttribute(CorrelationIdFilter.CORRELATION_ID_ATTRIBUTE);
        assertNotEquals("bad id\n<script>", id);
        // UUID.fromString throws if the value is not a UUID.
        assertEquals(id, UUID.fromString(id).toString());
        assertEquals(id, response.getHeader(HEADER));
    }

    /**
     * Rule AC-5: with no incoming id the service creates one.
     * Sends: no X-Correlation-Id header.
     * Expects: a UUID in the attribute, echoed in the response header.
     */
    @Test
    void absentId_createsUuid() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/genres");

        MockHttpServletResponse response = runFilter(request);

        String id = (String) request.getAttribute(CorrelationIdFilter.CORRELATION_ID_ATTRIBUTE);
        assertEquals(id, UUID.fromString(id).toString());
        assertEquals(id, response.getHeader(HEADER));
    }

    /**
     * Rule AC-5: the source address is the first X-Forwarded-For entry (the browser).
     * Sends: X-Forwarded-For: "198.51.100.4, 10.0.0.1".
     * Expects: source attribute "198.51.100.4".
     */
    @Test
    void forwardedFor_firstEntryIsSource() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/genres");
        request.setRemoteAddr("192.0.2.9");
        request.addHeader("X-Forwarded-For", "198.51.100.4, 10.0.0.1");

        runFilter(request);

        assertEquals("198.51.100.4", request.getAttribute(CorrelationIdFilter.SOURCE_IP_ATTRIBUTE));
    }

    /**
     * Rule AC-5: with no X-Forwarded-For the source is the connection's address.
     * Sends: remote address 192.0.2.9, no X-Forwarded-For.
     * Expects: source attribute "192.0.2.9".
     */
    @Test
    void noForwardedFor_usesRemoteAddr() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/genres");
        request.setRemoteAddr("192.0.2.9");

        runFilter(request);

        assertEquals("192.0.2.9", request.getAttribute(CorrelationIdFilter.SOURCE_IP_ATTRIBUTE));
    }

    /**
     * Rule AC-5: a value that is not an IP address is not trusted as the source.
     * Sends: X-Forwarded-For: evil, remote address 192.0.2.9.
     * Expects: source attribute "192.0.2.9".
     */
    @Test
    void nonIpForwardedFor_fallsBackToRemoteAddr() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/genres");
        request.setRemoteAddr("192.0.2.9");
        request.addHeader("X-Forwarded-For", "evil");

        runFilter(request);

        assertEquals("192.0.2.9", request.getAttribute(CorrelationIdFilter.SOURCE_IP_ATTRIBUTE));
    }

    /**
     * EDGE CASE (review of run 03): a header of only commas must not break the request.
     * Sends: X-Forwarded-For "," with remote address 192.0.2.9.
     * Expects: the request continues and the source address falls back to 192.0.2.9.
     */
    @Test
    void commasOnlyForwardedFor_fallsBackToRemoteAddr() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("192.0.2.9");
        request.addHeader("X-Forwarded-For", ",");

        MockHttpServletResponse response = runFilter(request);

        assertEquals("192.0.2.9", request.getAttribute(CorrelationIdFilter.SOURCE_IP_ATTRIBUTE));
        assertNotNull(response.getHeader(HEADER));
    }
}
