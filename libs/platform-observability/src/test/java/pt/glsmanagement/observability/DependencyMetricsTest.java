package pt.glsmanagement.observability;

import io.micrometer.core.instrument.MockClock;
import io.micrometer.core.instrument.simple.SimpleConfig;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class DependencyMetricsTest {
    @Test
    void recordsDurationExactlyOnceWithABoundedOutcomeLabel() {
        var clock = new MockClock();
        var registry = new SimpleMeterRegistry(SimpleConfig.DEFAULT, clock);
        try {
            var metrics = new JmlMetrics(registry);
            var attempt = metrics.start();
            clock.add(Duration.ofMillis(125));
            attempt.complete(JmlMetrics.Outcome.ALLOWED);
            attempt.complete(JmlMetrics.Outcome.ERROR);
            assertThat(registry.get(JmlMetrics.TIMER_NAME).tag("outcome", "allowed").timer().count()).isEqualTo(1);
            assertThat(registry.get(JmlMetrics.TIMER_NAME).tag("outcome", "allowed").timer()
                    .totalTime(TimeUnit.MILLISECONDS)).isEqualTo(125);
            assertThat(registry.get(JmlMetrics.TIMER_NAME).tag("outcome", "error").timer().count()).isZero();
            assertThat(registry.getMeters()).hasSize(5).allSatisfy(meter ->
                    assertThat(meter.getId().getTags()).hasSize(1).allSatisfy(tag ->
                            assertThat(tag.getKey()).isEqualTo("outcome")));
        } finally {
            registry.close();
        }
    }

    @Test
    void concurrentCompletionsNeverCountAnAttemptTwice() throws Exception {
        var registry = new SimpleMeterRegistry();
        try (var executor = Executors.newFixedThreadPool(8)) {
            var metrics = new JmlMetrics(registry);
            var attempts = IntStream.range(0, 100).mapToObj(ignored -> metrics.start()).toList();
            var tasks = attempts.stream().flatMap(attempt -> java.util.stream.Stream.<Callable<Void>>of(
                    () -> { attempt.complete(JmlMetrics.Outcome.ALLOWED); return null; },
                    () -> { attempt.complete(JmlMetrics.Outcome.CANCELLED); return null; })).toList();
            for (var result : executor.invokeAll(tasks)) result.get();
            assertThat(registry.get(JmlMetrics.TIMER_NAME).timers().stream().mapToLong(timer -> timer.count()).sum())
                    .isEqualTo(100);
        } finally {
            registry.close();
        }
    }

    @Test
    void classifiesTimeoutCausesNotSensitiveMessagesAndHandlesCycles() {
        assertThat(DependencyFailureClassifier.isTimeout(new IllegalStateException(new SocketTimeoutException()))).isTrue();
        assertThat(DependencyFailureClassifier.isTimeout(new HttpTimeoutException("redacted"))).isTrue();
        assertThat(DependencyFailureClassifier.isTimeout(new TimeoutException())).isTrue();
        assertThat(DependencyFailureClassifier.isTimeout(new IllegalStateException("password=timeout"))).isFalse();
        assertThat(DependencyFailureClassifier.isTimeout(null)).isFalse();
        var first = new IllegalStateException();
        var second = new IllegalStateException(first);
        first.initCause(second);
        assertThat(DependencyFailureClassifier.isTimeout(first)).isFalse();
    }
}
