package pt.glsmanagement.platform.servicecatalog;
import org.springframework.web.bind.annotation.*;
import java.util.*;
/** Minimal transport reference; never exposes supplier financial/contact data. */
@RestController
@RequestMapping({"/api/operational-services/carriers", "/api/catalog-service/operational-services/carriers"})
class CarrierReferenceController {
 private final SupplierCarrierLookup suppliers;
 CarrierReferenceController(SupplierCarrierLookup suppliers){this.suppliers=suppliers;}
 record Reference(UUID id,String designation) {}
 @GetMapping List<Reference> list(){return suppliers.list();}
 @GetMapping("/{id}") boolean active(@PathVariable UUID id){return suppliers.active(id);}
}
