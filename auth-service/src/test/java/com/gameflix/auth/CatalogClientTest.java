package com.gameflix.auth;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

/**
 * Tests Auth's call to Catalog with a fake server (run 14 review: the client itself was untested).
 */
class CatalogClientTest {

    /** Forget the request bound to the thread by a test. */
    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    /**
     * Rule (SPEC-R2 4.4, 3.2): the library delete carries the user's token and the request's
     * correlation id and source address.
     * Sends: deleteProfileLibrary("user-token", 41) while handling a request whose attributes hold
     * correlation id "abc-123" and source address "192.0.2.10"; the fake Catalog answers 204.
     * Expects: one DELETE to /api/v1/profiles/41/library with those three headers; no exception.
     */
    @Test
    void deleteProfileLibrary_sendsTokenAndCorrelationHeaders() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer catalog = MockRestServiceServer.bindTo(builder).build();
        CatalogClient client = new CatalogClient("http://catalog.test", builder);
        MockHttpServletRequest current = new MockHttpServletRequest();
        current.setAttribute(CorrelationIdFilter.CORRELATION_ID_ATTRIBUTE, "abc-123");
        current.setAttribute(CorrelationIdFilter.SOURCE_IP_ATTRIBUTE, "192.0.2.10");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(current));
        catalog.expect(requestTo("http://catalog.test/api/v1/profiles/41/library"))
                .andExpect(method(HttpMethod.DELETE))
                .andExpect(header("Authorization", "Bearer user-token"))
                .andExpect(header("X-Correlation-Id", "abc-123"))
                .andExpect(header("X-Forwarded-For", "192.0.2.10"))
                .andRespond(withStatus(HttpStatus.NO_CONTENT));

        client.deleteProfileLibrary("user-token", 41L);

        catalog.verify();
    }

    /**
     * Rule (SPEC-R2 4.4): any error answer from Catalog means "do not delete": the client throws
     * CatalogUnavailableException (→ 503).
     * Sends: deleteProfileLibrary with the fake Catalog answering 500, then (a new client) 401.
     * Expects: CatalogUnavailableException both times.
     */
    @Test
    void deleteProfileLibrary_errorAnswer_throwsCatalogUnavailable() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer catalog = MockRestServiceServer.bindTo(builder).build();
        CatalogClient client = new CatalogClient("http://catalog.test", builder);
        catalog.expect(requestTo("http://catalog.test/api/v1/profiles/41/library"))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
        assertThrows(CatalogUnavailableException.class, () -> client.deleteProfileLibrary("t", 41L));

        RestClient.Builder secondBuilder = RestClient.builder();
        MockRestServiceServer secondCatalog = MockRestServiceServer.bindTo(secondBuilder).build();
        CatalogClient secondClient = new CatalogClient("http://catalog.test", secondBuilder);
        secondCatalog.expect(requestTo("http://catalog.test/api/v1/profiles/41/library"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        assertThrows(CatalogUnavailableException.class, () -> secondClient.deleteProfileLibrary("t", 41L));
    }
}
