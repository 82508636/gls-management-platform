package pt.glsmanagement.platform.pricing;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.format.annotation.DateTimeFormat;
import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/api/pricing/customers/{customerId}")
class CustomerPricingController {
    private final CustomerPricing assignments;
    private final ServicePrices prices;
    CustomerPricingController(CustomerPricing assignments,ServicePrices prices){this.assignments=assignments;this.prices=prices;}
    record Update(UUID planId,@Min(0) long revision) {}
    @GetMapping("/plan") CustomerPricing.Assignment get(@PathVariable UUID customerId){return assignments.get(customerId);}
    @PutMapping("/plan") CustomerPricing.Assignment assign(@PathVariable UUID customerId,@Valid @RequestBody Update input,@AuthenticationPrincipal Jwt jwt){
        return assignments.assign(customerId,input.planId(),input.revision(),jwt.getSubject());
    }
    @GetMapping("/services") ServicePrices.CustomerOptions services(@PathVariable UUID customerId,
            @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate shipmentDate,
            @RequestParam String country,@RequestParam String postalCode){return prices.options(customerId,shipmentDate,country,postalCode);}
    @PostMapping("/quote") org.springframework.http.ResponseEntity<PricingQuote> quote(@PathVariable UUID customerId,@Valid @RequestBody ServicePrices.QuoteInput input){
        return org.springframework.http.ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore()).body(prices.quote(new ServicePrices.QuoteInput(input.planId(),input.routeCode(),input.country(),input.postalCode(),customerId,input.shipmentDate(),input.actualWeightKg(),input.parcelCount(),input.pieces(),input.feeInputs())));
    }
    @GetMapping("/quote") org.springframework.http.ResponseEntity<PricingQuote> preview(@PathVariable UUID customerId,
            @RequestParam(required=false) UUID planId,@RequestParam String routeCode,@RequestParam String country,@RequestParam String postalCode,
            @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate shipmentDate,@RequestParam java.math.BigDecimal actualWeightKg){
        if(actualWeightKg.signum()<=0)throw PricingException.invalidConfiguration();
        return org.springframework.http.ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                .body(prices.quote(new ServicePrices.QuoteInput(planId,routeCode,country,postalCode,customerId,shipmentDate,actualWeightKg)));
    }
}
