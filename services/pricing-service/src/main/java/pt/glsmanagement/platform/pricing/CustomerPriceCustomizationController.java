package pt.glsmanagement.platform.pricing;

import jakarta.validation.Valid;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;

@RestController
@RequestMapping("/api/pricing/customers/{customerId}")
class CustomerPriceCustomizationController {
    private final CustomerPriceCustomization customization;
    CustomerPriceCustomizationController(CustomerPriceCustomization customization){this.customization=customization;}
    @PutMapping("/custom-prices/{groupId}")
    CustomerPriceCustomization.Result save(@PathVariable UUID customerId,@PathVariable String groupId,@Valid @RequestBody CustomerPriceCustomization.Change input,@AuthenticationPrincipal Jwt jwt){
        var actor=jwt.getClaimAsString("preferred_username");
        return customization.save(customerId,groupId,input,actor==null||actor.isBlank()?jwt.getSubject():actor);
    }
    @GetMapping("/price-history") List<Map<String,Object>> history(@PathVariable UUID customerId){return customization.history(customerId);}
}
