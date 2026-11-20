package pt.glsmanagement.security;

import io.micrometer.core.instrument.MeterRegistry;
import pt.glsmanagement.observability.DependencyFailureClassifier;
import pt.glsmanagement.observability.JmlMetrics;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

final class RemoteIdentityAccessTokenValidator implements OAuth2TokenValidator<Jwt> {
    private static final OAuth2Error REVOKED = new OAuth2Error(
            "invalid_token", "The platform access was revoked or changed", null);
    private static final OAuth2Error UNAVAILABLE = new OAuth2Error(
            "invalid_token", "The platform access decision is unavailable", null);

    private final RestClient identity;
    private final JmlMetrics metrics;

    RemoteIdentityAccessTokenValidator(RestClient identity) {
        this.identity = identity;
        this.metrics = JmlMetrics.noop();
    }

    RemoteIdentityAccessTokenValidator(RestClient identity, MeterRegistry registry) {
        this.identity = identity;
        this.metrics = new JmlMetrics(registry);
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        var attempt = metrics.start();
        try {
            var decision = identity.get().uri("/internal/v1/identity-service/access-decisions/self")
                    .headers(headers -> headers.setBearerAuth(jwt.getTokenValue()))
                    .retrieve().body(AccessDecision.class);
            if (decision == null || decision.allowed() == null) {
                attempt.complete(JmlMetrics.Outcome.ERROR);
                return OAuth2TokenValidatorResult.failure(UNAVAILABLE);
            }
            attempt.complete(decision.allowed() ? JmlMetrics.Outcome.ALLOWED : JmlMetrics.Outcome.DENIED);
            return decision.allowed()
                    ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(REVOKED);
        } catch (RestClientException exception) {
            boolean timeout = DependencyFailureClassifier.isTimeout(exception)
                    || exception instanceof RestClientResponseException response
                            && (response.getStatusCode().value() == 408 || response.getStatusCode().value() == 504);
            attempt.complete(timeout
                    ? JmlMetrics.Outcome.TIMEOUT : JmlMetrics.Outcome.ERROR);
            return OAuth2TokenValidatorResult.failure(UNAVAILABLE);
        } finally {
            // Covers an unexpected runtime failure without changing its existing propagation behavior.
            attempt.complete(JmlMetrics.Outcome.ERROR);
        }
    }

    record AccessDecision(Boolean allowed) {}
}
