package pt.glsmanagement.platform.integration.vies;

import io.micrometer.core.instrument.MockClock;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleConfig;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import pt.glsmanagement.platform.customer.VatValidationProviderUnavailableException;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class ViesMetricsTest {
    private final MockClock clock = new MockClock();
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry(SimpleConfig.DEFAULT, clock);
    private final RestClient.Builder builder = RestClient.builder().baseUrl("https://vies.test");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final Semaphore permits = new Semaphore(1);

    @Test void negativeFiscalDecisionIsNotATechnicalFailure() {
        var client = client(1);
        server.expect(requestTo("https://vies.test/check-vat-number")).andRespond(request -> {
            clock.add(Duration.ofMillis(250));
            return withSuccess("{\"valid\":false}", MediaType.APPLICATION_JSON).createResponse(request);
        });
        assertThat(client.validate("PT", "PRIVATE-VAT").valid()).isFalse();
        assertThat(timer("requests", "invalid").count()).isEqualTo(1);
        assertThat(timer("attempts", "invalid").count()).isEqualTo(1);
        assertThat(timer("requests", "invalid").totalTime(TimeUnit.MILLISECONDS)).isEqualTo(250);
        assertThat(timer("requests", "error").count()).isZero();
        assertThat(timer("requests", "timeout").count()).isZero();
        assertPrivateLabelsNeverExist();
    }

    @Test void timeoutThenSuccessIsTwoAttemptsButOnlyOneSuccessfulValidation() {
        var client = client(3);
        server.expect(requestTo("https://vies.test/check-vat-number")).andRespond(request -> {
            clock.add(Duration.ofSeconds(1));
            throw new SocketTimeoutException("PRIVATE_PROVIDER_DETAIL");
        });
        server.expect(requestTo("https://vies.test/check-vat-number")).andRespond(request -> {
            clock.add(Duration.ofSeconds(2));
            return withSuccess("{\"valid\":true,\"name\":\"PRIVATE_NAME\",\"address\":\"PRIVATE_ADDRESS\"}",
                    MediaType.APPLICATION_JSON).createResponse(request);
        });
        assertThat(client.validate("PT", "PRIVATE-VAT").valid()).isTrue();
        assertThat(timer("requests", "valid").count()).isEqualTo(1);
        assertThat(timer("requests", "timeout").count()).isZero();
        assertThat(timer("attempts", "timeout").count()).isEqualTo(1);
        assertThat(timer("attempts", "valid").count()).isEqualTo(1);
        assertThat(timer("requests", "valid").totalTime(TimeUnit.SECONDS)).isEqualTo(3);
        assertThat(timer("attempts", "timeout").totalTime(TimeUnit.SECONDS)).isEqualTo(1);
        assertThat(timer("attempts", "valid").totalTime(TimeUnit.SECONDS)).isEqualTo(2);
        assertThat(permits.availablePermits()).isEqualTo(1);
        server.verify();
        assertPrivateLabelsNeverExist();
    }

    @Test void exhaustedTimeoutsAreNotFiscalNegativesAndReleaseThePermit() {
        var client = client(3);
        server.expect(times(3), requestTo("https://vies.test/check-vat-number")).andRespond(request -> {
            clock.add(Duration.ofSeconds(1));
            throw new SocketTimeoutException("PRIVATE_PROVIDER_DETAIL");
        });
        assertThatThrownBy(() -> client.validate("PT", "PRIVATE-VAT"))
                .isInstanceOf(VatValidationProviderUnavailableException.class);
        assertThat(timer("requests", "timeout").count()).isEqualTo(1);
        assertThat(timer("attempts", "timeout").count()).isEqualTo(3);
        assertThat(timer("requests", "invalid").count()).isZero();
        assertThat(permits.availablePermits()).isEqualTo(1);
        server.verify();
    }

    @Test void upstreamHttpAndProtocolErrorsHaveBoundedTechnicalOutcomes() {
        for (var response : new String[]{"{}", "{", "{\"actionSucceed\":false}"}) {
            server.reset();
            server.expect(requestTo("https://vies.test/check-vat-number"))
                    .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
            assertThatThrownBy(() -> client(1).validate("PT", "PRIVATE-VAT"))
                    .isInstanceOf(VatValidationProviderUnavailableException.class);
        }
        assertThat(timer("requests", "error").count()).isEqualTo(3);
        assertThat(timer("attempts", "error").count()).isEqualTo(3);
        server.reset();
        server.expect(requestTo("https://vies.test/check-vat-number")).andRespond(withStatus(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> client(3).validate("PT", "PRIVATE-VAT"))
                .isInstanceOf(VatValidationProviderUnavailableException.class);
        assertThat(timer("attempts", "error").count()).isEqualTo(4); // 4xx still not retried
        server.verify();
    }

    @Test void explicitProviderTimeoutAndHttp504AreTimeoutsNotFiscalNegatives() {
        var client = client(1);
        server.expect(requestTo("https://vies.test/check-vat-number")).andRespond(withSuccess(
                "{\"actionSucceed\":false,\"errorWrappers\":[{\"error\":\"TIMEOUT\",\"message\":\"PRIVATE\"}]}",
                MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.validate("PT", "PRIVATE-VAT"))
                .isInstanceOf(VatValidationProviderUnavailableException.class).hasMessageNotContaining("PRIVATE");
        server.reset();
        server.expect(requestTo("https://vies.test/check-vat-number")).andRespond(withStatus(HttpStatus.GATEWAY_TIMEOUT));
        assertThatThrownBy(() -> client.validate("PT", "PRIVATE-VAT"))
                .isInstanceOf(VatValidationProviderUnavailableException.class);
        assertThat(timer("requests", "timeout").count()).isEqualTo(2);
        assertThat(timer("attempts", "timeout").count()).isEqualTo(2);
    }

    @Test void saturatedLocalLimitRecordsBusyWithoutInventingAnHttpAttempt() {
        var client = new ViesVatValidationClient(builder.build(), new Semaphore(0), 3, Duration.ZERO, registry);
        assertThatThrownBy(() -> client.validate("PT", "PRIVATE-VAT"))
                .isInstanceOf(VatValidationProviderUnavailableException.class);
        assertThat(timer("requests", "busy").count()).isEqualTo(1);
        assertThat(registry.find("ltft.vies.attempts").timers().stream().mapToLong(Timer::count).sum()).isZero();
        server.verify();
    }

    @Test void interruptedRetryDoesNotAddAnotherAttemptOrLeakSemaphore() {
        var client = new ViesVatValidationClient(builder.build(), permits, 3, Duration.ofMillis(1), registry);
        server.expect(requestTo("https://vies.test/check-vat-number")).andRespond(request -> {
            Thread.currentThread().interrupt();
            return withServerError().createResponse(request);
        });
        try {
            assertThatThrownBy(() -> client.validate("PT", "PRIVATE-VAT"))
                    .isInstanceOf(VatValidationProviderUnavailableException.class);
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
            assertThat(timer("requests", "interrupted").count()).isEqualTo(1);
            assertThat(timer("attempts", "error").count()).isEqualTo(1);
            assertThat(permits.availablePermits()).isEqualTo(1);
            server.verify();
        } finally { Thread.interrupted(); }
    }

    private ViesVatValidationClient client(int attempts) {
        return new ViesVatValidationClient(builder.build(), permits, attempts, Duration.ZERO, registry);
    }
    private Timer timer(String operation, String outcome) {
        return registry.get("ltft.vies." + operation).tag("outcome", outcome).timer();
    }
    private void assertPrivateLabelsNeverExist() {
        assertThat(registry.getMeters()).hasSize(10); // six logical + four attempt timers only
        registry.getMeters().forEach(meter -> {
            assertThat(meter.getId().getTags()).hasSize(1);
            assertThat(meter.getId().getTags().getFirst().getKey()).isEqualTo("outcome");
            assertThat(meter.getId().getTag("outcome"))
                    .isIn(Set.of("valid", "invalid", "timeout", "error", "busy", "interrupted"));
            assertThat(meter.getId().toString()).doesNotContain("PRIVATE", "PT", "http", "traceId");
        });
    }
}
