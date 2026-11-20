package pt.glsmanagement.platform.shipment;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
class ShipmentController {
    private final ShipmentService service;
    @org.springframework.beans.factory.annotation.Autowired private CustomerRecipientPreferences recipientPreferences;

    ShipmentController(ShipmentService service) {
        this.service = service;
    }

    @GetMapping("/api/shipments")
    ShipmentPageResponse list(@RequestParam(defaultValue = "0") int page,
                              @RequestParam(defaultValue = "50") int size,
                              @Valid @org.springframework.web.bind.annotation.ModelAttribute ShipmentFilter filter) {
        return service.list(page, size, filter);
    }

    @PostMapping("/api/shipments")
    @ResponseStatus(HttpStatus.CREATED)
    ShipmentResponse create(@Valid @RequestBody ShipmentRequest request,
                            @AuthenticationPrincipal Jwt jwt) {
        return service.create(request, actor(jwt));
    }

    @GetMapping("/api/shipments/{id}")
    ShipmentResponse get(@PathVariable UUID id) {return service.get(id);}

    @GetMapping("/api/shipments/{id}/history")
    List<ShipmentHistory.Entry> history(@PathVariable UUID id) {return service.history(id);}

    record Edit(@jakarta.validation.constraints.NotNull @jakarta.validation.constraints.Min(0) Long revision,@jakarta.validation.constraints.NotNull @Valid ShipmentRequest shipment) {}
    record Notes(@jakarta.validation.constraints.NotNull @jakarta.validation.constraints.Min(0) Long revision,
        @jakarta.validation.constraints.Size(max=200) String driverName,
        @jakarta.validation.constraints.Size(max=30) String vehicleRegistration,
        @jakarta.validation.constraints.Size(max=4000) String deliveryNotes,
        @jakarta.validation.constraints.Size(max=4000) String internalNotes) {}

    @org.springframework.web.bind.annotation.PutMapping("/api/shipments/{id}/notes")
    ShipmentResponse notes(@PathVariable UUID id,@Valid @RequestBody Notes notes,
            @org.springframework.web.bind.annotation.RequestHeader("Idempotency-Key") String key,
            @AuthenticationPrincipal Jwt jwt) {return service.notes(id,notes,actor(jwt));}

    @org.springframework.web.bind.annotation.PutMapping("/api/shipments/{id}")
    ShipmentResponse update(@PathVariable UUID id,@Valid @RequestBody Edit edit,
            @org.springframework.web.bind.annotation.RequestHeader("Idempotency-Key") String key,
            @AuthenticationPrincipal Jwt jwt) {
        return service.update(id,edit.revision(),edit.shipment(),actor(jwt));
    }

    @PostMapping("/api/shipments/complete")
    @ResponseStatus(HttpStatus.CREATED)
    ShipmentResponse createComplete(@Valid @RequestBody ShipmentRequest request,
                                   @org.springframework.web.bind.annotation.RequestHeader("Idempotency-Key") String operationKey,
                                   @AuthenticationPrincipal Jwt jwt) {
        return service.createComplete(request, actor(jwt));
    }

    @GetMapping("/api/customers/{customerId}/services")
    List<CustomerAccountServiceResponse> customerServices(@PathVariable UUID customerId) {
        return service.customerServices(customerId);
    }

    @GetMapping("/api/shipments/customer/{customerId}/recipients")
    List<CustomerRecipientResponse> customerRecipients(@PathVariable UUID customerId,@RequestParam(defaultValue="false") boolean includeHidden) {
        return service.customerRecipients(customerId,includeHidden);
    }

    @org.springframework.web.bind.annotation.PutMapping("/api/shipments/customer/{customerId}/recipients/{sourceKey}")
    CustomerRecipientResponse updateRecipient(@PathVariable UUID customerId,@PathVariable @jakarta.validation.constraints.Pattern(regexp="[0-9a-f]{64}") String sourceKey,
            @Valid @RequestBody CustomerRecipientPreferences.Update input,@AuthenticationPrincipal Jwt jwt) {
        var existing=service.customerRecipients(customerId,true).stream().filter(row->row.sourceKey().equals(sourceKey)).findFirst().orElseThrow(ShipmentException::notFound);
        recipientPreferences.save(customerId,sourceKey,input,actor(jwt));
        return service.customerRecipients(customerId,true).stream().filter(row->row.sourceKey().equals(existing.sourceKey())).findFirst().orElseThrow(ShipmentException::notFound);
    }

    private static String actor(Jwt jwt) {
        var username = jwt == null ? null : jwt.getClaimAsString("preferred_username");
        return username == null || username.isBlank() ? "Sistema" : username;
    }
}
