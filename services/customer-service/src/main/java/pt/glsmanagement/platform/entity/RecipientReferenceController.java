package pt.glsmanagement.platform.entity;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping({"/internal/v1/recipients", "/internal/v1/customer-service/recipients"})
class RecipientReferenceController {
    private final RecipientRegistrationService service;

    RecipientReferenceController(RecipientRegistrationService service) {
        this.service = service;
    }

    @PostMapping("/register")
    RecipientResponse register(@Valid @RequestBody RecipientRegistration request) {
        return service.registerFromShipment(request);
    }
}
