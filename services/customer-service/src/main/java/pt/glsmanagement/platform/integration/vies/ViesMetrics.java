package pt.glsmanagement.platform.integration.vies;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.EnumMap;
import java.util.Locale;

/** Bounded outcomes only. Timer counts already count requests/attempts: no duplicate counters. */
final class ViesMetrics {
    enum Outcome { VALID, INVALID, TIMEOUT, ERROR, BUSY, INTERRUPTED }
    private final MeterRegistry registry;
    private final EnumMap<Outcome, Timer> requests = new EnumMap<>(Outcome.class);
    private final EnumMap<Outcome, Timer> attempts = new EnumMap<>(Outcome.class);

    ViesMetrics(MeterRegistry registry) {
        this.registry = registry;
        for (Outcome outcome : Outcome.values()) {
            requests.put(outcome, Timer.builder("ltft.vies.requests")
                    .description("Logical VIES validations including retry delays; no local-only validations")
                    .tag("outcome", outcome.name().toLowerCase(Locale.ROOT)).register(registry));
        }
        for (Outcome outcome : new Outcome[]{Outcome.VALID, Outcome.INVALID, Outcome.TIMEOUT, Outcome.ERROR}) {
            attempts.put(outcome, Timer.builder("ltft.vies.attempts")
                    .description("Actual VIES HTTP attempts including response deserialization")
                    .tag("outcome", outcome.name().toLowerCase(Locale.ROOT)).register(registry));
        }
    }

    Timer.Sample start() { return Timer.start(registry); }
    void requestFinished(Timer.Sample sample, Outcome outcome) { sample.stop(requests.get(outcome)); }
    void attemptFinished(Timer.Sample sample, Outcome outcome) { sample.stop(attempts.get(outcome)); }
}
