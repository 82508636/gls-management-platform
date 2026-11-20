package pt.glsmanagement.identity.domain;

import java.util.Set;
import java.util.UUID;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/** Initialise JWT validation and the real JML read path before dependants start. */
@Component("accessDecisionReadiness")
final class AccessDecisionReadiness implements ApplicationRunner, HealthIndicator, org.springframework.beans.factory.DisposableBean {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(AccessDecisionReadiness.class);
    private final IdentityAccessControl accessControl;
    private final KeycloakAdminClient keycloak;
    private final org.springframework.security.oauth2.jwt.JwtDecoder decoder;
    private volatile boolean ready;
    private final java.util.concurrent.ScheduledExecutorService retries = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon(true).name("identity-readiness").factory());
    private int failures;

    AccessDecisionReadiness(IdentityAccessControl accessControl, KeycloakAdminClient keycloak,
                            org.springframework.security.oauth2.jwt.JwtDecoder decoder) {
        this.accessControl = accessControl;
        this.keycloak = keycloak;
        this.decoder = decoder;
    }

    @Override
    public void run(ApplicationArguments args) {
        probe();
        if (!ready) retries.scheduleWithFixedDelay(this::probe, 5, 5, java.util.concurrent.TimeUnit.SECONDS);
    }

    void probe() {
        if (ready) return;
        long started = System.nanoTime();
        try {
            keycloak.verifyTokenValidation(decoder);
            // Initialise the real ORM/access-control path without storing a user.
            accessControl.isTokenAllowed("readiness-" + UUID.randomUUID(), Set.of());
            ready = true;
            retries.shutdown();
            LOG.info("JML authentication and read path ready durationMs={}", (System.nanoTime() - started) / 1_000_000);
        } catch (RuntimeException failure) {
            // Keep health DOWN and recover automatically. Never log HTTP bodies,
            // authentication material, or mark the service ready on a failed check.
            if (++failures == 1 || failures % 12 == 0)
                LOG.warn("JML readiness pending error={} attempt={}", failure.getClass().getSimpleName(), failures);
        }
    }

    @Override public void destroy() { retries.shutdownNow(); }

    @Override
    public Health health() {
        return ready ? Health.up().build() : Health.down().build();
    }
}
