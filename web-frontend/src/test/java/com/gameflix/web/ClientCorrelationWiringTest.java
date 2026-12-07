package com.gameflix.web;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Proves that the three service clients really send the correlation headers (run 03 review,
 * AC-6; docs/SPEC-R2.md section 3.2): removing {@code .requestInterceptor(...)} from any client
 * makes this test fail.
 *
 * <p>A tiny HTTP server from the JDK ({@code com.sun.net.httpserver}) listens on a free local port
 * in place of a service and remembers the headers of every call. No Spring context, no network
 * beyond this machine.
 */
class ClientCorrelationWiringTest {

    private HttpServer fakeService;
    private String baseUrl;

    // The X-Correlation-Id and X-Forwarded-For values of each call the fake service received.
    private final List<String> correlationIds = new ArrayList<>();
    private final List<String> forwardedFor = new ArrayList<>();

    /**
     * Starts the fake service (answers every path with the JSON array ["Action"]) and puts a
     * browser request from 192.0.2.77 into RequestContextHolder, as a page request would.
     */
    @BeforeEach
    void startFakeServiceAndBrowserRequest() throws IOException {
        fakeService = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        fakeService.createContext("/", exchange -> {
            correlationIds.add(exchange.getRequestHeaders().getFirst("X-Correlation-Id"));
            forwardedFor.add(exchange.getRequestHeaders().getFirst("X-Forwarded-For"));
            byte[] body = "[\"Action\"]".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        fakeService.start();
        baseUrl = "http://127.0.0.1:" + fakeService.getAddress().getPort();

        MockHttpServletRequest browserRequest = new MockHttpServletRequest();
        browserRequest.setRemoteAddr("192.0.2.77");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(browserRequest));
    }

    /** Stops the fake service and forgets the browser request. */
    @AfterEach
    void stop() {
        fakeService.stop(0);
        RequestContextHolder.resetRequestAttributes();
    }

    /**
     * Rule: every client registers CorrelationHeadersInterceptor, and one browser request uses
     * one correlation id for all its calls.
     * Sends: one call through CatalogClient, SubscriptionClient and AuthClient each, all during
     * the same browser request (the calls' JSON answers do not matter here).
     * Expects: three calls received, each with X-Forwarded-For 192.0.2.77 and the same UUID.
     */
    @Test
    void allThreeClients_sendBothHeaders_withOneIdPerBrowserRequest() {
        CorrelationHeadersInterceptor interceptor = new CorrelationHeadersInterceptor();

        new CatalogClient(baseUrl, interceptor).listGenres();
        callIgnoringAnswer(() -> new SubscriptionClient(baseUrl, interceptor).listPlans(null));
        callIgnoringAnswer(() -> new AuthClient(baseUrl, interceptor).me("any-token"));

        assertEquals(3, correlationIds.size());
        String firstId = correlationIds.get(0);
        assertNotNull(UUID.fromString(firstId));
        for (int call = 0; call < 3; call++) {
            assertEquals(firstId, correlationIds.get(call));
            assertEquals("192.0.2.77", forwardedFor.get(call));
        }
    }

    /**
     * Runs a client call whose answer cannot be turned into the client's record type (the fake
     * service always answers ["Action"]); only the headers it sent matter to this test.
     */
    private void callIgnoringAnswer(Runnable call) {
        try {
            call.run();
        } catch (RuntimeException unreadableAnswer) {
            // The request was still sent and recorded by the fake service.
        }
    }
}
