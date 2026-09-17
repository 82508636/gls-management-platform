package pt.glsmanagement.platform.shipment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;

@Component
class RemotePricingService {
    private final RestClient pricing;

    RemotePricingService(
            @Value("${ltft.integrations.pricing.base-url}") String baseUrl,
            @Value("${ltft.integrations.connect-timeout:2s}") Duration connectTimeout,
            @Value("${ltft.integrations.read-timeout:5s}") Duration readTimeout) {
        var requests = new SimpleClientHttpRequestFactory();
        requests.setConnectTimeout(connectTimeout);
        requests.setReadTimeout(readTimeout);
        pricing = RestClient.builder().baseUrl(baseUrl).requestFactory(requests)
                .requestInterceptor(new pt.glsmanagement.observability.InternalCorrelationInterceptor("pricing-service"))
                .build();
    }

    Shipment.PricingQuote quote(ShipmentRequest request) {
        var input = new QuoteRequest(request.pricingPlanId(), request.routeCode(), request.actualWeightKg(),
                request.parcelCount(), request.lengthCm(), request.widthCm(), request.heightCm());
        try {
            var response = pricing.post().uri("/internal/v1/pricing/quotes")
                    .headers(headers -> headers.setBearerAuth(RemoteCallSupport.bearerToken()))
                    .body(input).retrieve().body(QuoteResponse.class);
            if (response == null) throw ShipmentException.pricingUnavailable();
            return response.toDomain();
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().is4xxClientError()
                    && exception.getStatusCode().value() != 401
                    && exception.getStatusCode().value() != 403) {
                throw ShipmentException.invalidData();
            }
            throw ShipmentException.pricingUnavailable();
        } catch (RestClientException exception) {
            throw ShipmentException.pricingUnavailable();
        }
    }

    private record QuoteRequest(UUID planId, String routeCode, BigDecimal actualWeightKg, int parcelCount,
                                BigDecimal lengthCm, BigDecimal widthCm, BigDecimal heightCm) {}
    private record QuoteResponse(UUID planId, String planCode, int planVersion, UUID routeId, String routeCode,
                                 String routeDesignation, String destinationCountry, BigDecimal actualWeightKg,
                                 BigDecimal volumetricWeightKg, BigDecimal chargeableWeightKg, BigDecimal basePrice,
                                 BigDecimal fuelSurcharge, BigDecimal subtotal, BigDecimal vat, BigDecimal total,
                                 String currency) {
        Shipment.PricingQuote toDomain() {
            return new Shipment.PricingQuote(planId, planCode, planVersion, routeId, routeCode, routeDesignation,
                    destinationCountry, actualWeightKg, volumetricWeightKg, chargeableWeightKg, basePrice,
                    fuelSurcharge, subtotal, vat, total, currency);
        }
    }
}
