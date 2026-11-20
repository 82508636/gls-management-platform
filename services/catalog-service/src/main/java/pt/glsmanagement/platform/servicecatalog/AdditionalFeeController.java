package pt.glsmanagement.platform.servicecatalog;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import static pt.glsmanagement.platform.servicecatalog.AdditionalFeeDtos.*;

@RestController
@RequestMapping({"/api/additional-fees", "/api/catalog-service/additional-fees"})
class AdditionalFeeController {
    private final AdditionalFeeService service;
    AdditionalFeeController(AdditionalFeeService service) { this.service=service; }
    @GetMapping List<Response> list() { return service.list(); }
    @GetMapping("/{id}") Response get(@PathVariable UUID id) { return service.get(id); }
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    Response create(@Valid @RequestBody Request request, @AuthenticationPrincipal Jwt jwt) { return service.create(request, actor(jwt)); }
    @PutMapping("/{id}")
    Response update(@PathVariable UUID id, @Valid @RequestBody Request request, @AuthenticationPrincipal Jwt jwt) { return service.update(id, request, actor(jwt)); }
    private String actor(Jwt jwt) {
        var name=jwt.getClaimAsString("preferred_username");
        return name==null?jwt.getSubject():name;
    }
}
