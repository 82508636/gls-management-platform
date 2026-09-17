package pt.glsmanagement.observability;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.composite.CompositeMeterRegistry;

import java.util.EnumMap;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/** Bounded JML labels: identifiers, credentials, exception messages and URLs are never dimensions. */
public final class JmlMetrics {
    public static final String TIMER_NAME = "ltft.jml.requests";

    public enum Outcome { ALLOWED, DENIED, TIMEOUT, ERROR, CANCELLED }

    private final MeterRegistry registry;
    private final EnumMap<Outcome, Timer> timers = new EnumMap<>(Outcome.class);

    public JmlMetrics(MeterRegistry registry) {
        this.registry = registry;
        for (var outcome : Outcome.values()) {
            timers.put(outcome, Timer.builder(TIMER_NAME)
                    .description("Duration and outcome of a remote JML access-decision query")
                    .tag("outcome", outcome.name().toLowerCase(Locale.ROOT)).register(registry));
        }
    }

    public static JmlMetrics noop() { return new JmlMetrics(new CompositeMeterRegistry()); }

    public Attempt start() { return new Attempt(Timer.start(registry)); }

    public final class Attempt {
        private final Timer.Sample sample;
        private final AtomicBoolean finished = new AtomicBoolean();

        private Attempt(Timer.Sample sample) { this.sample = sample; }

        /** Cancellation and completion can race; each subscribed query is counted once. */
        public void complete(Outcome outcome) {
            if (finished.compareAndSet(false, true)) sample.stop(timers.get(outcome));
        }
    }
}
