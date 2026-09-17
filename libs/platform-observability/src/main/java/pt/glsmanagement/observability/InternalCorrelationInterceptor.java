package pt.glsmanagement.observability;

import java.io.IOException;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

/** Opt in only on platform-internal clients; never forward context globally to third parties. */
public final class InternalCorrelationInterceptor implements ClientHttpRequestInterceptor {
    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(InternalCorrelationInterceptor.class);
    private final String target;
    public InternalCorrelationInterceptor(String target) {
        if (!target.matches("[a-z-]{1,40}")) throw new IllegalArgumentException("Invalid target name");
        this.target = target;
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        String id = CorrelationId.current();
        request.getHeaders().remove(CorrelationId.HEADER);
        if (id != null) request.getHeaders().set(CorrelationId.HEADER, id);
        long started = System.nanoTime();
        int status = 0;
        String failure = "none";
        try {
            var response = execution.execute(request, body);
            status = response.getStatusCode().value();
            return response;
        } catch (IOException | RuntimeException exception) {
            failure = exception.getClass().getSimpleName();
            throw exception;
        } finally {
            LOG.info("internal.response traceId={} target={} status={} durationMs={} error={}",
                    id == null ? "none" : id, target, status,
                    (System.nanoTime() - started) / 1_000_000, failure);
        }
    }
}
