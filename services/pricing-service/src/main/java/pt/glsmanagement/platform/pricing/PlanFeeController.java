package pt.glsmanagement.platform.pricing;

import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import java.util.UUID;

@RestController
@RequestMapping("/api/pricing/plans/{planId}/fee")
class PlanFeeController {
    private final ServicePrices prices;
    PlanFeeController(ServicePrices prices){this.prices=prices;}
    @GetMapping ServicePrices.FeeAssignment get(@PathVariable UUID planId){return prices.feeAssignment(planId);}
    @PutMapping ServicePrices.FeeAssignment save(@PathVariable UUID planId,@RequestBody ServicePrices.FeeAssignment input,@AuthenticationPrincipal Jwt jwt){
        return prices.assignFee(planId,input,jwt.getSubject());
    }
}
