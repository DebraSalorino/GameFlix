package com.gameflix.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Gives every request a correlation id and a source address, before anything else runs.
 *
 * <p>Where it sits: the first servlet filter, before Spring Security and every controller. It
 * reads {@code X-Correlation-Id} and {@code X-Forwarded-For} (sent by the web frontend), stores
 * them as request attributes for {@link AuditService}, and echoes the id in the response.
 *
 * <p>Satisfies docs/SPEC-R2.md section 3.2 ("A service that receives no correlation id makes
 * one"; REQ-CMP-009).
 */
// @Component: Spring creates it and, because it is a Filter, adds it to the servlet filter chain.
// @Order(HIGHEST_PRECEDENCE): run before all other filters, including Spring Security's.
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

    /** Request attribute that holds this request's correlation id. */
    public static final String CORRELATION_ID_ATTRIBUTE = "gameflix.correlationId";

    /** Request attribute that holds the caller's (browser's) address. */
    public static final String SOURCE_IP_ATTRIBUTE = "gameflix.sourceIp";

    // The header names (docs/SPEC-R2.md section 3.2).
    public static final String CORRELATION_ID_HEADER = "X-Correlation-Id";
    public static final String FORWARDED_FOR_HEADER = "X-Forwarded-For";

    // SECURITY: an incoming id is kept only if it is short and plain (letters, digits, hyphens),
    // so a caller cannot put line breaks or markup into the audit log through this header.
    private static final Pattern SAFE_CORRELATION_ID = Pattern.compile("[A-Za-z0-9-]{1,64}");

    // An IPv4 address (four numbers with dots) or an IPv6 address (hex digits and colons).
    private static final Pattern IPV4 = Pattern.compile("\\d{1,3}(\\.\\d{1,3}){3}");
    private static final Pattern IPV6 = Pattern.compile("[0-9A-Fa-f:]{2,45}");

    // The audit_log.source_ip column holds at most 45 characters (the longest IPv6 text).
    private static final int MAX_SOURCE_IP_LENGTH = 45;

    /**
     * Stores the correlation id and source address on the request, then lets it continue.
     *
     * @param request     the incoming request
     * @param response    the response (gains the X-Correlation-Id header)
     * @param filterChain the rest of the filters and the controller
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        // Keep a well-formed incoming id; otherwise make a new random one.
        String correlationId = request.getHeader(CORRELATION_ID_HEADER);
        if (correlationId == null || !SAFE_CORRELATION_ID.matcher(correlationId).matches()) {
            correlationId = UUID.randomUUID().toString();
        }

        // The browser's address, as forwarded by the frontend; otherwise whoever connected.
        String sourceIp = request.getRemoteAddr();
        String forwardedFor = request.getHeader(FORWARDED_FOR_HEADER);
        if (forwardedFor != null) {
            // "browser, proxy1, proxy2": the first entry is the original client. The limit -1
            // keeps empty entries, so a header of only commas gives "" here instead of failing.
            String firstEntry = forwardedFor.split(",", -1)[0].trim();
            if (looksLikeIpAddress(firstEntry)) {
                // SECURITY: anyone who can reach this service directly can send this header, so
                // the address is a record, not a proof (docs/TECH_DEBT.md).
                sourceIp = firstEntry;
            }
        }

        // Never store more than the column holds (an IPv6 address with a zone id can be longer).
        if (sourceIp != null && sourceIp.length() > MAX_SOURCE_IP_LENGTH) {
            sourceIp = sourceIp.substring(0, MAX_SOURCE_IP_LENGTH);
        }

        // Hand both values to the rest of this request (AuditService reads them), and tell the
        // caller which id this request was logged under.
        request.setAttribute(CORRELATION_ID_ATTRIBUTE, correlationId);
        request.setAttribute(SOURCE_IP_ATTRIBUTE, sourceIp);
        response.setHeader(CORRELATION_ID_HEADER, correlationId);

        filterChain.doFilter(request, response);
    }

    /**
     * Checks the shape of an address taken from a header, so only something that looks like an
     * address reaches the audit log (docs/SPEC-R2.md section 3.2, D-81).
     *
     * @param value a candidate address
     * @return true if it is shaped like an IPv4 or IPv6 address
     */
    private boolean looksLikeIpAddress(String value) {
        if (IPV4.matcher(value).matches()) {
            return true;
        }
        // An IPv6 address always has at least one colon.
        return IPV6.matcher(value).matches() && value.contains(":");
    }
}
