package pt.glsmanagement.platform.pricing;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.UUID;

@RestController
@RequestMapping({"/internal/v1/pricing", "/internal/v1/pricing-service/pricing"})
class PricingQuoteController {
    private final ServicePrices service;

    PricingQuoteController(ServicePrices service) { this.service = service; }

    @PostMapping("/quotes")
    PricingQuote quote(@Valid @RequestBody QuoteRequest request) {
        java.util.List<ShipmentWeight.Piece> pieces=java.util.List.of();
        if(request.lengthCm()!=null||request.widthCm()!=null||request.heightCm()!=null) {
            try { pieces=java.util.List.of(new ShipmentWeight.Piece(request.parcelCount(),null,request.actualWeightKg().divide(BigDecimal.valueOf(request.parcelCount())),request.lengthCm(),request.widthCm(),request.heightCm())); }
            catch(ArithmeticException e){throw PricingException.weightInvalid("Indique o peso por unidade nas linhas da mercadoria.");}
        }
        return service.quote(new ServicePrices.QuoteInput(request.planId(),request.routeCode(),request.country(),request.postalCode(),request.customerId(),request.shipmentDate(),request.actualWeightKg(),request.parcelCount(),pieces));
    }

    record QuoteRequest(
            UUID planId,
            @NotBlank String routeCode,
            @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal actualWeightKg,
            @Min(1) int parcelCount,
            @DecimalMin(value = "0", inclusive = false) BigDecimal lengthCm,
            @DecimalMin(value = "0", inclusive = false) BigDecimal widthCm,
            @DecimalMin(value = "0", inclusive = false) BigDecimal heightCm,
            @NotNull UUID customerId,
            @NotNull java.time.LocalDate shipmentDate,
            @NotBlank String country,
            @NotBlank String postalCode) {}
}
