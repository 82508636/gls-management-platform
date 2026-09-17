package pt.glsmanagement.platform.integration.vies;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import pt.glsmanagement.observability.DependencyFailureClassifier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import pt.glsmanagement.platform.customer.VatValidationGateway;
import pt.glsmanagement.platform.customer.VatValidationProviderUnavailableException;

import java.time.Duration;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.concurrent.Semaphore;

@Component
class ViesVatValidationClient implements VatValidationGateway {
    private final RestClient restClient;
    private final Semaphore requestPermits;
    private final int maxAttempts;
    private final Duration retryDelay;
    private final ViesMetrics metrics;

    @Autowired
    ViesVatValidationClient(
            @Qualifier("viesRestClient") RestClient restClient,
            @Qualifier("viesRequestPermits") Semaphore requestPermits,
            ViesProperties properties, MeterRegistry registry) {
        this(restClient, requestPermits, properties.maxAttempts(), properties.retryDelay(), registry);
    }

    ViesVatValidationClient(RestClient restClient, Semaphore requestPermits) {
        this(restClient, requestPermits, 1, Duration.ZERO);
    }

    ViesVatValidationClient(
            RestClient restClient, Semaphore requestPermits, int maxAttempts, Duration retryDelay) {
        this(restClient, requestPermits, maxAttempts, retryDelay, new SimpleMeterRegistry());
    }

    ViesVatValidationClient(RestClient restClient, Semaphore requestPermits, int maxAttempts,
            Duration retryDelay, MeterRegistry registry) {
        this.restClient = restClient;
        this.requestPermits = requestPermits;
        this.maxAttempts = maxAttempts;
        this.retryDelay = retryDelay;
        this.metrics = new ViesMetrics(registry);
    }

    @Override
    public Result validate(String countryCode, String vatNumber) {
        var sample = metrics.start();
        var outcome = ViesMetrics.Outcome.ERROR;
        boolean acquired = false;
        try {
            if (!requestPermits.tryAcquire()) {
                outcome = ViesMetrics.Outcome.BUSY;
                throw new VatValidationProviderUnavailableException();
            }
            acquired = true;
            VatValidationProviderUnavailableException lastFailure = null;
            for (int attempt = 1; attempt <= maxAttempts; attempt++) {
                try {
                    var result = timedAttempt(countryCode, vatNumber);
                    outcome = result.valid() ? ViesMetrics.Outcome.VALID : ViesMetrics.Outcome.INVALID;
                    return result;
                } catch (RestClientResponseException exception) {
                    if (exception.getStatusCode().is4xxClientError()) {
                        throw new VatValidationProviderUnavailableException(exception);
                    }
                    lastFailure = new VatValidationProviderUnavailableException(exception);
                } catch (RestClientException exception) {
                    lastFailure = new VatValidationProviderUnavailableException(exception);
                } catch (VatValidationProviderUnavailableException exception) {
                    lastFailure = exception;
                }
                if (attempt < maxAttempts) pauseBeforeRetry();
            }
            throw lastFailure == null ? new VatValidationProviderUnavailableException() : lastFailure;
        } catch (VatValidationProviderUnavailableException exception) {
            if (outcome != ViesMetrics.Outcome.BUSY) {
                outcome = Thread.currentThread().isInterrupted() ? ViesMetrics.Outcome.INTERRUPTED
                        : isTimeout(exception) ? ViesMetrics.Outcome.TIMEOUT : ViesMetrics.Outcome.ERROR;
            }
            throw exception;
        } finally {
            if (acquired) requestPermits.release();
            metrics.requestFinished(sample, outcome);
        }
    }

    private Result timedAttempt(String countryCode, String vatNumber) {
        var sample = metrics.start();
        var outcome = ViesMetrics.Outcome.ERROR;
        try {
            var result = requestValidation(countryCode, vatNumber);
            outcome = result.valid() ? ViesMetrics.Outcome.VALID : ViesMetrics.Outcome.INVALID;
            return result;
        } catch (RuntimeException exception) {
            if (isTimeout(exception)) outcome = ViesMetrics.Outcome.TIMEOUT;
            throw exception;
        } finally {
            metrics.attemptFinished(sample, outcome);
        }
    }

    private static boolean isTimeout(Throwable failure) {
        if (DependencyFailureClassifier.isTimeout(failure)) return true;
        // Inspect only bounded cause types/statuses, never provider text or personal data.
        for (int depth = 0; failure != null && depth < 16; depth++, failure = failure.getCause()) {
            if (failure instanceof RestClientResponseException http
                    && (http.getStatusCode().value() == 408 || http.getStatusCode().value() == 504)) return true;
        }
        return false;
    }

    private Result requestValidation(String countryCode, String vatNumber) {
        var response = restClient.post().uri("/check-vat-number")
                .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                .body(new ViesRequest(countryCode, vatNumber)).retrieve().body(ViesResponse.class);
        if (response == null || response.valid() == null || Boolean.FALSE.equals(response.actionSucceed())) {
            if (response != null && response.errorWrappers() != null && response.errorWrappers().stream()
                    .anyMatch(error -> error != null && "TIMEOUT".equals(error.error()))) {
                throw new VatValidationProviderUnavailableException(new SocketTimeoutException("VIES reported timeout"));
            }
            throw new VatValidationProviderUnavailableException();
        }
        return new Result(
                response.valid(), response.name(), response.address(), response.traderStreet(),
                response.traderPostalCode(), response.traderCity());
    }

    private void pauseBeforeRetry() {
        try {
            Thread.sleep(retryDelay.toMillis());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new VatValidationProviderUnavailableException(exception);
        }
    }

    private record ViesRequest(String countryCode, String vatNumber) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ViesResponse(
            Boolean valid, Boolean actionSucceed, String name, String address,
            String traderStreet, String traderPostalCode, String traderCity, List<ViesError> errorWrappers) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ViesError(String error) {}
}
