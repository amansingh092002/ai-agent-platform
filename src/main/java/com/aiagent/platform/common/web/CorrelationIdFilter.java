package com.aiagent.platform.common.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Assigns every request a correlation id, for tracing one request across logs and, on error,
 * back to the caller. Generates a new one unless the client already supplied a valid {@code
 * X-Request-Id}; puts it in {@link MDC} (so every log line for this request/thread carries it,
 * including in {@link GlobalExceptionHandler}), echoes it back on the response header, and
 * always clears the MDC entry afterward -- Tomcat threads are pooled and reused, so leaving it
 * set would leak this request's id into whatever the next request on that thread logs.
 *
 * <p>Deliberately registered (see {@code WebObservabilityConfig}) with {@code
 * Ordered.HIGHEST_PRECEDENCE}, ahead of Spring Security's entire filter chain -- so the id is
 * present in logs and response headers even for requests Spring Security itself rejects (e.g. a
 * missing/invalid JWT), not only ones that reach a controller.
 */
public class CorrelationIdFilter extends OncePerRequestFilter {

    public static final String HEADER_NAME = "X-Request-Id";
    public static final String MDC_KEY = "requestId";

    private static final int MAX_LENGTH = 100;

    /** Deliberately conservative: an incoming id is only ever echoed back into logs and response headers, so it must not be able to carry a header/log injection payload (CRLF, control characters, etc). */
    private static final Pattern VALID_ID = Pattern.compile("[A-Za-z0-9._-]{1,100}");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String incoming = request.getHeader(HEADER_NAME);
        String requestId = isValid(incoming) ? incoming : UUID.randomUUID().toString();

        MDC.put(MDC_KEY, requestId);
        response.setHeader(HEADER_NAME, requestId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }

    private boolean isValid(String value) {
        return value != null && value.length() <= MAX_LENGTH && VALID_ID.matcher(value).matches();
    }
}
