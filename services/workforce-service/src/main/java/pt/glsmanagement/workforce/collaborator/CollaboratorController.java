package pt.glsmanagement.workforce.collaborator;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import static pt.glsmanagement.workforce.collaborator.CollaboratorDtos.*;

@RestController @RequestMapping({"/api/collaborators", "/api/workforce-service/collaborators"})
class CollaboratorController {
    private final CollaboratorService service;
    CollaboratorController(CollaboratorService service){this.service=service;}
    @GetMapping PageResponse list(@RequestParam(defaultValue="") String query,@RequestParam(required=false) Boolean active,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size){return service.list(query,active,page,size);}
    @GetMapping("/{id}") Response get(@PathVariable UUID id){return service.get(id);}
    @PutMapping("/{id}/personal-data") Response updatePersonal(@PathVariable UUID id,@Valid @RequestBody PersonalUpdate request,@AuthenticationPrincipal Jwt jwt){return service.updatePersonal(id,request,Optional.ofNullable(jwt.getClaimAsString("preferred_username")).orElse(jwt.getSubject()));}
    @PostMapping @ResponseStatus(HttpStatus.CREATED) Response create(@Valid @RequestBody Request request,@AuthenticationPrincipal Jwt jwt){return service.create(request,Optional.ofNullable(jwt.getClaimAsString("preferred_username")).orElse(jwt.getSubject()));}
}
