package pt.glsmanagement.observability;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.core.Ordered;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import java.net.URI;
import static org.assertj.core.api.Assertions.*;

@ExtendWith(OutputCaptureExtension.class)
class CorrelationTest {
    private final CorrelationServletFilter filter = new CorrelationServletFilter();

    @Test void acceptsOnlyOneBoundedSafeHeader() {
        assertThat(CorrelationId.resolve(List.of("request-123"))).isEqualTo("request-123");
        for (var values : List.of(List.<String>of(), List.of(""), List.of("bad\r\ninjected"),
                List.of("x".repeat(101)), List.of("one", "two"), List.of("one,two"))) {
            assertThatCode(() -> UUID.fromString(CorrelationId.resolve(values))).doesNotThrowAnyException();
        }
        assertThatCode(() -> UUID.fromString(CorrelationId.resolve(null))).doesNotThrowAnyException();
    }

    @Test void registersExactlyOnceBeforeSecurityEvenWithoutJml() {
        new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(CorrelationServletAutoConfiguration.class))
                .withPropertyValues("ltft.security.identity.enabled=false")
                .run(context -> {
                    assertThat(context).hasSingleBean(FilterRegistrationBean.class);
                    assertThat(context.getBean(FilterRegistrationBean.class).getOrder())
                            .isEqualTo(Ordered.HIGHEST_PRECEDENCE);
                });
    }

    @Test void propagatesOnErrorsAndRestoresExistingMdc(CapturedOutput output) throws Exception {
        var request = request("failure-123");
        request.setQueryString("password=PRIVATE_QUERY");
        request.addHeader("Authorization", "Bearer PRIVATE_TOKEN");
        request.setContent("PRIVATE_BODY".getBytes());
        var response = new MockHttpServletResponse();
        MDC.put(CorrelationId.MDC_KEY, "previous");
        try {
            assertThatThrownBy(() -> filter.doFilter(request, response, (req, res) -> {
                assertThat(CorrelationId.current()).isEqualTo("failure-123");
                throw new ServletException("PRIVATE_EXCEPTION");
            })).isInstanceOf(ServletException.class);
            assertThat(MDC.get(CorrelationId.MDC_KEY)).isEqualTo("previous");
            assertThat(response.getHeader(CorrelationId.HEADER)).isEqualTo("failure-123");
            assertThat(output.getAll()).contains("traceId=failure-123", "status=500")
                    .doesNotContain("PRIVATE_QUERY", "PRIVATE_TOKEN", "PRIVATE_BODY", "PRIVATE_EXCEPTION");
        } finally { MDC.clear(); }
    }

    @Test void concurrentRequestsPropagateToInternalCallsAndCleanReusedThreads() throws Exception {
        var barrier = new CyclicBarrier(8);
        var interceptor = new InternalCorrelationInterceptor("customer-service");
        try (var workers = Executors.newFixedThreadPool(8)) {
            var jobs = IntStream.range(0, 64).mapToObj(index -> (Callable<Void>) () -> {
                String id = "parallel-" + index;
                assertThat(CorrelationId.current()).isNull();
                var response = new MockHttpServletResponse();
                filter.doFilter(request(id), response, (req, res) -> {
                    try { barrier.await(10, java.util.concurrent.TimeUnit.SECONDS); }
                    catch (Exception failure) { throw new ServletException(failure); }
                    assertThat(CorrelationId.current()).isEqualTo(id);
                    var outbound = new MockClientHttpRequest(HttpMethod.GET, URI.create("http://internal/api/test"));
                    interceptor.intercept(outbound, new byte[0], (http, body) -> {
                        assertThat(http.getHeaders().getFirst(CorrelationId.HEADER)).isEqualTo(id);
                        return new MockClientHttpResponse(new byte[0], HttpStatus.OK);
                    }).close();
                });
                assertThat(response.getHeader(CorrelationId.HEADER)).isEqualTo(id);
                assertThat(CorrelationId.current()).isNull();
                return null;
            }).toList();
            for (var future : workers.invokeAll(jobs)) future.get();
        }
    }

    @Test void asyncRedispatchKeepsRequestIdAndDoesNotInheritWorkerMdc() throws Exception {
        var request = request("original-id");
        request.setAttribute(CorrelationId.ATTRIBUTE, "original-id");
        request.setDispatcherType(DispatcherType.ASYNC);
        filter.doFilter(request, new MockHttpServletResponse(), (req, res) ->
                assertThat(CorrelationId.current()).isEqualTo("original-id"));
        assertThat(CorrelationId.current()).isNull();
    }

    @Test void errorResponseResetCannotEraseOrReplaceTheReference() throws Exception {
        var response = new MockHttpServletResponse();
        filter.doFilter(request("reset-id"), response, (req, res) -> {
            var http = (jakarta.servlet.http.HttpServletResponse) res;
            http.reset();
            http.setHeader(CorrelationId.HEADER, "wrong-id");
            http.sendError(403);
        });
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getHeaders(CorrelationId.HEADER)).containsExactly("reset-id");
    }

    @Test void interceptorDoesNotLeakSensitiveContentOrStaleHeaders(CapturedOutput output) throws Exception {
        var outbound = new MockClientHttpRequest(HttpMethod.POST, URI.create("http://internal/PRIVATE_URI"));
        outbound.getHeaders().setBearerAuth("PRIVATE_TOKEN");
        outbound.getHeaders().set(CorrelationId.HEADER, "stale");
        var interceptor = new InternalCorrelationInterceptor("identity-service");
        assertThatThrownBy(() -> interceptor.intercept(outbound, "PRIVATE_BODY".getBytes(), (http, body) -> {
            assertThat(http.getHeaders().containsKey(CorrelationId.HEADER)).isFalse();
            throw new java.io.IOException("PRIVATE_EXCEPTION");
        })).isInstanceOf(java.io.IOException.class);
        assertThat(output.getAll()).contains("target=identity-service", "error=IOException")
                .doesNotContain("PRIVATE_URI", "PRIVATE_TOKEN", "PRIVATE_BODY", "PRIVATE_EXCEPTION");
    }

    private MockHttpServletRequest request(String id) {
        var request = new MockHttpServletRequest("GET", "/api/example");
        request.addHeader(CorrelationId.HEADER, id);
        return request;
    }
}
