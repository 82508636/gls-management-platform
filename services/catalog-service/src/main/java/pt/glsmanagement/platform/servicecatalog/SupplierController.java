package pt.glsmanagement.platform.servicecatalog;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import static pt.glsmanagement.platform.servicecatalog.SupplierDtos.*;

@RestController @RequestMapping("/api/suppliers")
class SupplierController {
    private final SupplierService service;
    SupplierController(SupplierService service) { this.service=service; }
    @GetMapping List<Response> list() { return service.list(); }
    @GetMapping("/{id}") Response get(@PathVariable UUID id) { return service.get(id); }
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    Response create(@Valid @RequestBody Request request,@AuthenticationPrincipal Jwt jwt) { return service.create(request,actor(jwt)); }
    @PutMapping("/{id}") Response update(@PathVariable UUID id,@Valid @RequestBody Request request,@AuthenticationPrincipal Jwt jwt) { return service.update(id,request,actor(jwt)); }
    @GetMapping("/categories") List<CategoryResponse> categories() { return service.categories(); }
    @PostMapping("/categories") @ResponseStatus(HttpStatus.CREATED)
    CategoryResponse createCategory(@Valid @RequestBody CategoryRequest request,@AuthenticationPrincipal Jwt jwt) { return service.saveCategory(null,request,actor(jwt)); }
    @PutMapping("/categories/{id}") CategoryResponse updateCategory(@PathVariable UUID id,@Valid @RequestBody CategoryRequest request,@AuthenticationPrincipal Jwt jwt) { return service.saveCategory(id,request,actor(jwt)); }
    private String actor(Jwt jwt) { return Optional.ofNullable(jwt.getClaimAsString("preferred_username")).orElse(jwt.getSubject()); }
}
