package pt.glsmanagement.platform.shipment;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

@RestController
@RequestMapping("/api/shipments/tasks")
class PickupTaskController {
    private final JdbcTemplate db;
    private final RestClient workforce;
    PickupTaskController(JdbcTemplate db,@Value("${ltft.integrations.workforce.base-url}") String workforceUrl){
        this.db=db; this.workforce=RestClient.builder().baseUrl(workforceUrl).build();
    }
    record Driver(UUID id,String code,String name) {}
    record Update(@NotNull Long version,@NotNull String status,UUID driverId) {}
    private static final String ELIGIBLE=" s.form_details IS NOT NULL AND s.form_details->>'noPickup'='false' AND s.form_details->'pickup' IS NOT NULL AND s.shipment_status <> 'CANCELLED' AND NOT EXISTS (SELECT 1 FROM collection_requests c WHERE c.shipment_id=s.id AND c.status='CANCELLED') ";
    @GetMapping
    List<Map<String,Object>> list() {
        return db.queryForList("SELECT s.id AS \"shipmentId\", s.shipment_number AS \"shipmentNumber\", s.customer_name AS \"customerName\", s.customer_code AS \"customerCode\", s.shipment_date AS \"date\", s.parcel_count AS \"parcelCount\", s.actual_weight_kg AS \"weightKg\", s.form_details->'pickup'->>'address' AS address, s.form_details->'pickup'->>'locality' AS locality, s.form_details->'pickup'->>'designation' AS designation, s.form_details->>'goods' AS goods, c.number AS \"collectionNumber\", CASE WHEN c.status='COLLECTED' THEN 'COMPLETED' ELSE COALESCE(t.status,'PENDING') END AS status, t.driver_id AS \"driverId\", t.driver_name AS \"driverName\", COALESCE(t.version,0) AS version FROM shipments s LEFT JOIN pickup_tasks t ON t.shipment_id=s.id LEFT JOIN collection_requests c ON c.shipment_id=s.id WHERE "+ELIGIBLE+" AND COALESCE(t.status,'PENDING') <> 'DELETED' ORDER BY s.shipment_date DESC,s.shipment_number DESC");
    }
    @PostMapping("/{id}") @Transactional
    Map<String,Object> update(@PathVariable UUID id,@Valid @RequestBody Update request,@AuthenticationPrincipal Jwt jwt){
        if(!Set.of("PENDING","ASSIGNED","COMPLETED","DELETED").contains(request.status()) || request.version()<0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var rows=db.queryForList("SELECT s.id FROM shipments s WHERE s.id=? AND "+ELIGIBLE+" FOR UPDATE",id);
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if(!"DELETED".equals(request.status()) && !db.queryForList("SELECT id FROM collection_requests WHERE shipment_id=? AND status='COLLECTED'",UUID.class,id).isEmpty())throw new ResponseStatusException(HttpStatus.CONFLICT);
        var existing=db.queryForList("SELECT status,version,driver_id,driver_name FROM pickup_tasks WHERE shipment_id=?",id);
        long version=existing.isEmpty()?0:((Number)existing.get(0).get("version")).longValue();
        if(version!=request.version() || (!existing.isEmpty() && "DELETED".equals(existing.get(0).get("status"))))throw new ResponseStatusException(HttpStatus.CONFLICT);
        UUID driverId=null;String driverName=null;
        if("ASSIGNED".equals(request.status())){
            if(request.driverId()==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            try {
                var driver=workforce.get().uri("/api/workforce-service/reference-data/drivers/{id}",request.driverId()).headers(h->h.setBearerAuth(jwt.getTokenValue())).retrieve().body(Driver.class);
                if(driver==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                driverId=driver.id();driverName=driver.name();
            } catch(RestClientException ex){throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Não foi possível validar o motorista.");}
        } else if("COMPLETED".equals(request.status())) {
            if(existing.isEmpty() || !"ASSIGNED".equals(existing.get(0).get("status")))throw new ResponseStatusException(HttpStatus.CONFLICT);
            driverId=(UUID)existing.get(0).get("driver_id");driverName=(String)existing.get(0).get("driver_name");
        }
        String actor=Optional.ofNullable(jwt.getClaimAsString("preferred_username")).orElse(jwt.getSubject());
        db.update("INSERT INTO pickup_tasks(shipment_id,driver_id,driver_name,status,version,updated_by) VALUES(?,?,?,?,1,?) ON CONFLICT(shipment_id) DO UPDATE SET driver_id=excluded.driver_id,driver_name=excluded.driver_name,status=excluded.status,version=pickup_tasks.version+1,updated_at=CURRENT_TIMESTAMP,updated_by=excluded.updated_by",id,driverId,driverName,request.status(),actor);
        if("COMPLETED".equals(request.status()))
            db.update("UPDATE collection_requests SET status='COLLECTED',version=version+1,updated_at=CURRENT_TIMESTAMP,updated_by=? WHERE shipment_id=? AND status IN ('REQUESTED','SCHEDULED','IN_COLLECTION')",actor,id);
        return Map.of("ok",true);
    }
}
