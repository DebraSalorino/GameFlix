package com.gameflix.auth;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.ConnectException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Tests Auth's call to Subscription for the data export with a fake server (run 23-data-export,
 * spec.md contract {@code SubscriptionClient}, AC-2; docs/SPEC-R2.md section 4.6).
 *
 * <p>Where it sits: no Spring. {@link MockRestServiceServer} stands in for the Subscription
 * Service: it checks each request the client sends and answers with what the test chose.
 */
class SubscriptionClientTest {

    /** Forget the request bound to the thread by a test. */
    // @AfterEach: runs after every test.
    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    /**
     * Rule AC-2 (spec.md contract): the export call carries the user's token and the request's
     * correlation headers, and returns Subscription's JSON object as a map.
     * Sends: exportMyData("user-token") while handling a request whose attributes hold
     * correlation id "abc-123" and source address "192.0.2.10"; the fake Subscription answers 200
     * {"subscriptions":[],"invoices":[],"sessions":[]}.
     * Expects: one GET to /api/v1/me/export with those three headers; the map has the three keys.
     */
    @Test
    void exportMyData_sendsTokenAndReturnsTheMap() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer subscription = MockRestServiceServer.bindTo(builder).build();
        SubscriptionClient client = new SubscriptionClient("http://subscription.test", builder);
        MockHttpServletRequest current = new MockHttpServletRequest();
        current.setAttribute(CorrelationIdFilter.CORRELATION_ID_ATTRIBUTE, "abc-123");
        current.setAttribute(CorrelationIdFilter.SOURCE_IP_ATTRIBUTE, "192.0.2.10");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(current));
        subscription.expect(requestTo("http://subscription.test/api/v1/me/export"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer user-token"))
                .andExpect(header("X-Correlation-Id", "abc-123"))
                .andExpect(header("X-Forwarded-For", "192.0.2.10"))
                .andRespond(withSuccess("{\"subscriptions\":[],\"invoices\":[],\"sessions\":[]}",
                        MediaType.APPLICATION_JSON));

        Map<String, Object> answer = client.exportMyData("user-token");

        subscription.verify();
        assertEquals(List.of(), answer.get("subscriptions"));
        assertEquals(List.of(), answer.get("invoices"));
        assertEquals(List.of(), answer.get("sessions"));
    }

    /**
     * Rule AC-2 (idea.md failure cases: unreachable while collecting → 503): an error answer
     * means the export cannot be made.
     * Sends: exportMyData with the fake Subscription answering 500.
     * Expects: ExportUnavailableException.
     */
    @Test
    void exportMyData_errorAnswer_throwsExportUnavailable() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer subscription = MockRestServiceServer.bindTo(builder).build();
        SubscriptionClient client = new SubscriptionClient("http://subscription.test", builder);
        subscription.expect(requestTo("http://subscription.test/api/v1/me/export"))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThrows(ExportUnavailableException.class, () -> client.exportMyData("t"));
    }

    /**
     * Rule AC-2 (idea.md failure cases): Subscription not reachable at all.
     * Sends: exportMyData with the fake server failing the connection (ConnectException).
     * Expects: ExportUnavailableException.
     */
    @Test
    void exportMyData_unreachable_throwsExportUnavailable() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer subscription = MockRestServiceServer.bindTo(builder).build();
        SubscriptionClient client = new SubscriptionClient("http://subscription.test", builder);
        subscription.expect(requestTo("http://subscription.test/api/v1/me/export"))
                .andRespond(withException(new ConnectException("Connection refused")));

        assertThrows(ExportUnavailableException.class, () -> client.exportMyData("t"));
    }
}
