package pt.glsmanagement.observability;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import java.io.IOException;
import java.util.Collections;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

/** MDC is scoped to each servlet dispatch, including failures and reused worker threads. */
public final class CorrelationServletFilter extends OncePerRequestFilter {
    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(CorrelationServletFilter.class);

    @Override protected boolean shouldNotFilterAsyncDispatch() { return false; }
    @Override protected boolean shouldNotFilterErrorDispatch() { return false; }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String id = (String) request.getAttribute(CorrelationId.ATTRIBUTE);
        if (!CorrelationId.valid(id)) {
            id = CorrelationId.resolve(Collections.list(request.getHeaders(CorrelationId.HEADER)));
            request.setAttribute(CorrelationId.ATTRIBUTE, id);
        }
        response.setHeader(CorrelationId.HEADER, id);
        final String canonicalId = id;
        var correlatedResponse = new HttpServletResponseWrapper(response) {
            @Override public void reset() {
                super.reset();
                super.setHeader(CorrelationId.HEADER, canonicalId);
            }
            @Override public void setHeader(String name, String value) {
                super.setHeader(name, name.equalsIgnoreCase(CorrelationId.HEADER) ? canonicalId : value);
            }
            @Override public void addHeader(String name, String value) {
                if (name.equalsIgnoreCase(CorrelationId.HEADER)) super.setHeader(name, canonicalId);
                else super.addHeader(name, value);
            }
        };
        String previous = MDC.get(CorrelationId.MDC_KEY);
        long started = System.nanoTime();
        String failure = "none";
        try {
            MDC.put(CorrelationId.MDC_KEY, id);
            chain.doFilter(request, correlatedResponse);
        } catch (IOException | ServletException | RuntimeException exception) {
            failure = exception.getClass().getSimpleName();
            throw exception;
        } finally {
            // No URI/query, principal, body, headers, exception message or stack trace.
            String scope = request.getRequestURI().startsWith("/api/") ? "api"
                    : request.getRequestURI().startsWith("/internal/") ? "internal" : "other";
            if (!scope.equals("other") && !request.isAsyncStarted()) {
                LOG.info("request.completed traceId={} scope={} method={} status={} durationMs={} error={}",
                        id, scope, CorrelationId.method(request.getMethod()),
                        failure.equals("none") ? response.getStatus() : 500,
                        (System.nanoTime() - started) / 1_000_000, failure);
            }
            if (previous == null) MDC.remove(CorrelationId.MDC_KEY);
            else MDC.put(CorrelationId.MDC_KEY, previous);
        }
    }
}
