package pt.glsmanagement.platform.pricing;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import java.util.*;
@RestController
@RequestMapping("/api/pricing/plans/{planId}/service-prices")
class ServicePriceController {
 private final ServicePrices prices;
 ServicePriceController(ServicePrices prices){this.prices=prices;}
 @GetMapping List<ServicePrices.Saved> list(@PathVariable UUID planId){return prices.list(planId);}
 @PutMapping("/{groupId}") ServicePrices.Saved save(@PathVariable UUID planId,@PathVariable String groupId,@Valid @RequestBody ServicePrices.Grid grid,@AuthenticationPrincipal Jwt jwt){
   String actor=jwt.getClaimAsString("preferred_username");return prices.save(planId,groupId,grid,actor==null?jwt.getSubject():actor);
 }
}
