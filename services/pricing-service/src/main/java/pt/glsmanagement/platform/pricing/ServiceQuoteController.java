package pt.glsmanagement.platform.pricing;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
@RestController
class ServiceQuoteController {
 private final ServicePrices prices;
 ServiceQuoteController(ServicePrices prices){this.prices=prices;}
 @PostMapping({"/internal/v1/pricing/service-quotes", "/internal/v1/pricing-service/pricing/service-quotes"}) PricingQuote quote(@Valid @RequestBody ServicePrices.QuoteInput input){return prices.quote(input);}
}
