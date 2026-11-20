package pt.glsmanagement.platform.pricing;

import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/api/pricing/customers/{customerId}/fees/{feeId}")
class CustomerFeeController {
    private final CustomerFeeService service;
    CustomerFeeController(CustomerFeeService service){this.service=service;}
    @GetMapping CustomerFeeService.Snapshot get(@PathVariable UUID customerId,@PathVariable UUID feeId){return service.get(customerId,feeId);}
    @PutMapping CustomerFeeService.Snapshot save(@PathVariable UUID customerId,@PathVariable UUID feeId,@Valid @RequestBody CustomerFeeService.Change change,@AuthenticationPrincipal Jwt jwt){
        var actor=jwt.getClaimAsString("preferred_username");
        return service.save(customerId,feeId,change,actor==null||actor.isBlank()?jwt.getSubject():actor);
    }
}
