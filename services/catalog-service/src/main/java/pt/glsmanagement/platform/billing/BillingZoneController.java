package pt.glsmanagement.platform.billing;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.*;

import static pt.glsmanagement.platform.billing.BillingZoneDtos.*;

@RestController
@RequestMapping({"/api/billing/zones", "/api/catalog-service/billing/zones"})
class BillingZoneController {
    private final BillingZoneService service;
    BillingZoneController(BillingZoneService service) { this.service = service; }

    @GetMapping List<Response> list(@RequestParam(required = false) Boolean active) { return service.list(active); }
    @GetMapping("/matching") Set<UUID> matching(@RequestParam String country,@RequestParam String postalCode) { return service.matching(country,postalCode); }
    @GetMapping("/postal-prefix-validation") PostalPrefixValidation validatePrefix(@RequestParam String country,@RequestParam String postalCode) { return service.validatePrefix(country,postalCode); }
    @GetMapping("/{id}/postal-reference") PostalReferencePage reference(@PathVariable UUID id, @RequestParam(defaultValue = "") String search, @RequestParam(defaultValue = "0") int page) { return service.referenceCodes(id, search, page); }
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    Response create(@Valid @RequestBody CreateRequest request, @AuthenticationPrincipal Jwt jwt) {
        return service.create(request, actor(jwt));
    }
    @PutMapping("/{id}")
    Response update(@PathVariable UUID id, @Valid @RequestBody UpdateRequest request, @AuthenticationPrincipal Jwt jwt) {
        return service.update(id, request, actor(jwt));
    }
    @PatchMapping("/{id}/status")
    Response status(@PathVariable UUID id, @Valid @RequestBody StatusRequest request, @AuthenticationPrincipal Jwt jwt) {
        return service.status(id, request.active(), actor(jwt));
    }

    private static String actor(Jwt jwt) {
        var value = jwt == null ? null : jwt.getClaimAsString("preferred_username");
        return value == null || value.isBlank() ? "Sistema" : value;
    }
}

