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
        var pieces=request.pieces();
        if(request.lengthCm()!=null||request.widthCm()!=null||request.heightCm()!=null) {
            if(pieces!=null&&!pieces.isEmpty())throw ShipmentException.invalidData();
            try { pieces=java.util.List.of(new ShipmentRequest.Piece(request.parcelCount(),null,request.actualWeightKg().divide(BigDecimal.valueOf(request.parcelCount())),request.lengthCm(),request.widthCm(),request.heightCm())); }
            catch(ArithmeticException e){throw ShipmentException.weightInvalid("Indique o peso por unidade nas linhas da mercadoria.");}
        }
        var input = new ServiceQuoteRequest(request.pricingPlanId(),request.routeCode(),request.recipient().country(),request.recipient().postalCode(),request.customerId(),request.shipmentDate(),request.actualWeightKg(),request.parcelCount(),pieces,request.feeInputs());
        try {
            var response = pricing.post().uri("/internal/v1/pricing-service/pricing/service-quotes")
                    .headers(headers -> headers.setBearerAuth(RemoteCallSupport.bearerToken()))
                    .body(input).retrieve().body(QuoteResponse.class);
            if (response == null) throw ShipmentException.pricingUnavailable();
            return response.toDomain();
        } catch (RestClientResponseException exception) {
            if(exception.getStatusCode().value()==400) {
                try {
                    var body=new com.fasterxml.jackson.databind.ObjectMapper().readTree(exception.getResponseBodyAsString());
                    if("INVALID_WEIGHT".equals(body.path("code").asText()))throw ShipmentException.weightInvalid(body.path("message").asText());
                    if("INVALID_CALCULATION".equals(body.path("code").asText()))throw ShipmentException.calculationInvalid(body.path("message").asText());
                } catch(java.io.IOException ignored) { }
            }
            if(exception.getStatusCode().value()==422)throw ShipmentException.ineligibleDestination();
            if(exception.getStatusCode().value()==409)throw ShipmentException.customerPricingInvalid();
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
    private record ServiceQuoteRequest(UUID planId,String routeCode,String country,String postalCode,UUID customerId,java.time.LocalDate shipmentDate,BigDecimal actualWeightKg,int parcelCount,java.util.List<ShipmentRequest.Piece> pieces,ShipmentRequest.FeeInputs feeInputs) {}
    private record QuoteResponse(UUID planId, String planCode, int planVersion, UUID routeId, String routeCode,
                                 String routeDesignation, String destinationCountry, BigDecimal actualWeightKg,
                                 BigDecimal volumetricWeightKg, BigDecimal chargeableWeightKg, BigDecimal basePrice,
                                 BigDecimal fuelSurcharge, BigDecimal subtotal, BigDecimal vat, BigDecimal total,
                                 String currency,com.fasterxml.jackson.databind.JsonNode breakdown) {
        Shipment.PricingQuote toDomain() {
            return new Shipment.PricingQuote(planId, planCode, planVersion, routeId, routeCode, routeDesignation,
                    destinationCountry, actualWeightKg, volumetricWeightKg, chargeableWeightKg, basePrice,
                    fuelSurcharge, subtotal, vat, total, currency,breakdown);
        }
    }
}
