package pt.glsmanagement.platform.servicecatalog;
import org.springframework.web.bind.annotation.*;
import java.util.*;
/** Minimal transport reference; never exposes supplier financial/contact data. */
@RestController
@RequestMapping({"/api/operational-services/carriers", "/api/catalog-service/operational-services/carriers"})
class CarrierReferenceController {
 private final SupplierRepository suppliers;
 CarrierReferenceController(SupplierRepository suppliers){this.suppliers=suppliers;}
 record Reference(UUID id,String designation) {}
 @GetMapping List<Reference> list(){return suppliers.findAllByOrderByCodeAsc().stream().filter(s->s.data.active()&&s.data.carrier()).map(s->new Reference(s.id,s.data.shortName())).toList();}
 @GetMapping("/{id}") boolean active(@PathVariable UUID id){return suppliers.findById(id).map(s->s.data.active()&&s.data.carrier()).orElse(false);}
}
