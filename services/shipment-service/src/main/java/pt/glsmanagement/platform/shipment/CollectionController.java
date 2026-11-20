package pt.glsmanagement.platform.shipment;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.http.HttpStatus;
import java.util.UUID;
import static pt.glsmanagement.platform.shipment.CollectionDtos.*;

@RestController
@RequestMapping("/api/shipments/collections")
class CollectionController {
    private final CollectionService service;
    CollectionController(CollectionService service){this.service=service;}
    @GetMapping Page list(@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="25")int size,@RequestParam(defaultValue="")String query,@RequestParam(required=false)Status status){return service.list(page,size,query,status);}
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    Response create(@Valid @RequestBody ShipmentRequest data,@RequestHeader("Idempotency-Key") String key,@AuthenticationPrincipal Jwt jwt){return service.create(data,actor(jwt));}
    @GetMapping("/{id}") Response get(@PathVariable UUID id){return service.find(id);}
    @PutMapping("/{id}")
    Response update(@PathVariable UUID id,@Valid @RequestBody Update request,@RequestHeader("Idempotency-Key") String key,@AuthenticationPrincipal Jwt jwt){return service.update(id,request,actor(jwt));}
    @PostMapping("/{id}/status")
    Response status(@PathVariable UUID id,@Valid @RequestBody StateChange request,@AuthenticationPrincipal Jwt jwt){return service.status(id,request,actor(jwt));}
    private static String actor(Jwt jwt){String name=jwt.getClaimAsString("preferred_username");return name==null?jwt.getSubject():name;}
}
