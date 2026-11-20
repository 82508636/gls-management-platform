package pt.glsmanagement.platform.shipment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;

@Component
class RemoteCustomerService {
    private final RestClient customer;

    RemoteCustomerService(
            @Value("${ltft.integrations.customer.base-url}") String baseUrl,
            @Value("${ltft.integrations.connect-timeout:2s}") Duration connectTimeout,
            @Value("${ltft.integrations.read-timeout:5s}") Duration readTimeout) {
        var requests = new SimpleClientHttpRequestFactory();
        requests.setConnectTimeout(connectTimeout);
        requests.setReadTimeout(readTimeout);
        customer = RestClient.builder().baseUrl(baseUrl).requestFactory(requests)
                .requestInterceptor(new pt.glsmanagement.observability.InternalCorrelationInterceptor("customer-service"))
                .build();
    }

    Shipment.CustomerSnapshot customer(UUID id) {
        try {
            var response = customer.get().uri("/internal/v1/customer-service/customers/{id}/shipment-snapshot", id)
                    .headers(headers -> headers.setBearerAuth(RemoteCallSupport.bearerToken()))
                    .retrieve().body(CustomerSnapshotResponse.class);
            if (response == null) throw ShipmentException.customerUnavailable();
            return new Shipment.CustomerSnapshot(response.code(), response.name());
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().value() == 404) throw ShipmentException.notFound();
            throw ShipmentException.customerUnavailable();
        } catch (RestClientException exception) {
            throw ShipmentException.customerUnavailable();
        }
    }

    Shipment.RecipientSnapshot register(RecipientRegistration request) {
        try {
            var response = customer.post().uri("/internal/v1/customer-service/recipients/register")
                    .headers(headers -> headers.setBearerAuth(RemoteCallSupport.bearerToken()))
                    .body(request).retrieve().body(RecipientResponse.class);
            if (response == null) throw ShipmentException.customerUnavailable();
            return new Shipment.RecipientSnapshot(response.id(), response.code(), response.designation(),
                    response.address(), response.postalCode(), response.locality(), response.country());
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().is4xxClientError()
                    && exception.getStatusCode().value() != 401
                    && exception.getStatusCode().value() != 403) {
                throw ShipmentException.invalidData();
            }
            throw ShipmentException.customerUnavailable();
        } catch (RestClientException exception) {
            throw ShipmentException.customerUnavailable();
        }
    }

    private record CustomerSnapshotResponse(String code, String name) {}
    private record RecipientResponse(UUID id, String code, String designation, String contactName, String address,
                                     String postalCode, String locality, String country, String email, String phone,
                                     String mobile, OffsetDateTime lastUsedAt) {}
}
