package pt.glsmanagement.platform.security;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import pt.glsmanagement.security.LegacyReservationGuard;

@Configuration
@ConditionalOnProperty(name="ltft.supplier.legacy-guard-enabled", havingValue="true")
class LegacyReservationGuardConfiguration {
    record Reservation(Boolean reserved) {}

    @Bean LegacyReservationGuard legacyReservationGuard(@Value("${ltft.supplier.legacy-catalog-url}") String baseUrl) {
        // This local-only cutover accepts exactly the internal catalogue host.
        // Never send bearer credentials to an arbitrary or redirected address.
        if (!"http://catalog-service:8085".equals(baseUrl)) throw new IllegalArgumentException("Invalid legacy catalogue URL");
        var http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build();
        var factory=new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(10));
        var client=RestClient.builder().requestFactory(factory).build();
        URI endpoint=URI.create(baseUrl+"/internal/legacy-supplier-reservation");
        return create(client, endpoint);
    }

    static LegacyReservationGuard create(RestClient client, URI endpoint) {
        return (key,token) -> {
            Reservation result=client.get().uri(endpoint).headers(h -> {
                h.setBearerAuth(token); h.set("X-Legacy-Operation-Key",key);
                h.setCacheControl("no-store");
            }).retrieve().onStatus(status -> status.value()!=200, (request,response) -> {
                throw new IllegalStateException("Legacy reservation state unavailable");
            }).body(Reservation.class);
            if (result==null || result.reserved()==null) throw new IllegalStateException("Legacy reservation state unavailable");
            return result.reserved();
        };
    }
}
