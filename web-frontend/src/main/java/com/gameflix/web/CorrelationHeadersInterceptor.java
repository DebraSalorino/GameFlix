package com.gameflix.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.IOException;
import java.util.UUID;

/**
 * Adds {@code X-Correlation-Id} and {@code X-Forwarded-For} to every call the frontend makes to a
 * service, so the services' audit logs can tie their rows to one browser request and its address.
 *
 * <p>Where it sits: inside each service client's {@code RestClient} ({@link AuthClient},
 * {@link CatalogClient}, {@link SubscriptionClient}): page controller → client → <b>this
 * interceptor</b> → HTTP call. It reads the browser's request through {@code RequestContextHolder}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 3.2 ("The frontend creates one X-Correlation-Id (a random
 * UUID) per browser request and sends it, with X-Forwarded-For (the browser's address), on every
 * call to a service").
 */
// @Component: Spring creates one shared instance and injects it into the three clients.
@Component
public class CorrelationHeadersInterceptor implements ClientHttpRequestInterceptor {

    /** Request attribute holding the correlation id of the current browser request. */
    public static final String CORRELATION_ID_ATTRIBUTE = "gameflix.web.correlationId";

    // The header names the services read (their CorrelationIdFilter).
    static final String CORRELATION_ID_HEADER = "X-Correlation-Id";
    static final String FORWARDED_FOR_HEADER = "X-Forwarded-For";

    /**
     * Adds the two headers, then sends the call on.
     *
     * @param request   the outgoing call to a service
     * @param body      its body
     * @param execution sends the call
     * @return the service's response
     * @throws IOException if the call fails
     */
    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        HttpServletRequest browserRequest = currentBrowserRequest();

        // No browser request (for example a call made outside a page): a fresh id, no address.
        if (browserRequest == null) {
            request.getHeaders().set(CORRELATION_ID_HEADER, UUID.randomUUID().toString());
            return execution.execute(request, body);
        }

        // One id per browser request: the first call creates it, later calls of the same page reuse it.
        String correlationId = (String) browserRequest.getAttribute(CORRELATION_ID_ATTRIBUTE);
        if (correlationId == null) {
            correlationId = UUID.randomUUID().toString();
            browserRequest.setAttribute(CORRELATION_ID_ATTRIBUTE, correlationId);
        }
        request.getHeaders().set(CORRELATION_ID_HEADER, correlationId);

        // The browser's address as this frontend sees it.
        request.getHeaders().set(FORWARDED_FOR_HEADER, browserRequest.getRemoteAddr());
        return execution.execute(request, body);
    }

    /**
     * @return the browser request this thread is handling, or null outside a request
     */
    private HttpServletRequest currentBrowserRequest() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servletAttributes) {
            return servletAttributes.getRequest();
        }
        return null;
    }
}
