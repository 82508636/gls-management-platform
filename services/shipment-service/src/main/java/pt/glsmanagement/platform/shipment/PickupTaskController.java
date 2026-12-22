package pt.glsmanagement.platform.shipment;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import java.time.Duration;

@RestController
@RequestMapping("/api/shipments/tasks")
class PickupTaskController {
    private final JdbcTemplate db;
    private final RestClient workforce;
    PickupTaskController(JdbcTemplate db,@Value("${ltft.integrations.workforce.base-url}") String workforceUrl){
        this.db=db; var factory=new SimpleClientHttpRequestFactory();factory.setConnectTimeout(Duration.ofSeconds(2));factory.setReadTimeout(Duration.ofSeconds(5));
        this.workforce=RestClient.builder().baseUrl(workforceUrl).requestFactory(factory).build();
    }
    record Driver(UUID id,String code,String name) {}
    record Update(@NotNull Long version,@NotNull String status,UUID driverId) {}
    record DriverUpdate(@NotNull Long version) {}
    private static final String ELIGIBLE=" s.form_details IS NOT NULL AND s.form_details->>'noPickup'='false' AND s.form_details->'pickup' IS NOT NULL AND s.shipment_status <> 'CANCELLED' AND NOT EXISTS (SELECT 1 FROM collection_requests c WHERE c.shipment_id=s.id AND c.status='CANCELLED') ";
    @GetMapping
    List<Map<String,Object>> list() {
        return db.queryForList("SELECT s.id AS \"shipmentId\", s.shipment_number AS \"shipmentNumber\", s.customer_name AS \"customerName\", s.customer_code AS \"customerCode\", s.shipment_date AS \"date\", s.parcel_count AS \"parcelCount\", s.actual_weight_kg AS \"weightKg\", s.form_details->'pickup'->>'address' AS address, s.form_details->'pickup'->>'locality' AS locality, s.form_details->'pickup'->>'designation' AS designation, s.form_details->>'goods' AS goods, c.number AS \"collectionNumber\", CASE WHEN c.status='COLLECTED' THEN 'COMPLETED' ELSE COALESCE(t.status,'PENDING') END AS status, t.driver_id AS \"driverId\", t.driver_name AS \"driverName\", COALESCE(t.version,0) AS version FROM shipments s LEFT JOIN pickup_tasks t ON t.shipment_id=s.id LEFT JOIN collection_requests c ON c.shipment_id=s.id WHERE "+ELIGIBLE+" AND COALESCE(t.status,'PENDING') <> 'DELETED' ORDER BY s.shipment_date DESC,s.shipment_number DESC");
    }
    @GetMapping("/driver") @Transactional(readOnly=true)
    List<Map<String,Object>> ownTasks(@AuthenticationPrincipal Jwt jwt) {
        Driver driver=self(jwt);
        return list().stream().filter(row -> "PENDING".equals(row.get("status")) ||
                ("ASSIGNED".equals(row.get("status")) && driver.id().equals(row.get("driverId")))).toList();
    }
    @PostMapping("/{id}/accept") @Transactional
    Map<String,Object> accept(@PathVariable UUID id,@Valid @RequestBody DriverUpdate request,@AuthenticationPrincipal Jwt jwt){
        Driver driver=self(jwt);lockEligible(id);
        if(request.version()<0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var existing=db.queryForList("SELECT status,version FROM pickup_tasks WHERE shipment_id=?",id);
        long version=existing.isEmpty()?0:((Number)existing.get(0).get("version")).longValue();
        if(version!=request.version()||(!existing.isEmpty()&&!"PENDING".equals(existing.get(0).get("status")))||collected(id))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"A tarefa já foi aceite ou alterada.");
        db.update("INSERT INTO pickup_tasks(shipment_id,driver_id,driver_name,status,version,updated_by) VALUES(?,?,?,'ASSIGNED',1,?) ON CONFLICT(shipment_id) DO UPDATE SET driver_id=excluded.driver_id,driver_name=excluded.driver_name,status='ASSIGNED',version=pickup_tasks.version+1,updated_at=CURRENT_TIMESTAMP,updated_by=excluded.updated_by",id,driver.id(),driver.name(),actor(jwt));
        return Map.of("ok",true);
    }
    @PostMapping("/{id}/complete") @Transactional
    Map<String,Object> complete(@PathVariable UUID id,@Valid @RequestBody DriverUpdate request,@AuthenticationPrincipal Jwt jwt){
        Driver driver=self(jwt);lockEligible(id);
        if(request.version()<0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var existing=db.queryForList("SELECT status,version,driver_id FROM pickup_tasks WHERE shipment_id=?",id);
        if(existing.isEmpty()||!"ASSIGNED".equals(existing.get(0).get("status"))||
                ((Number)existing.get(0).get("version")).longValue()!=request.version()||
                !driver.id().equals(existing.get(0).get("driver_id"))||collected(id))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"A tarefa não está atribuída a este motorista ou já foi alterada.");
        String actor=actor(jwt);
        db.update("UPDATE pickup_tasks SET status='COMPLETED',version=version+1,updated_at=CURRENT_TIMESTAMP,updated_by=? WHERE shipment_id=?",actor,id);
        db.update("UPDATE collection_requests SET status='COLLECTED',version=version+1,updated_at=CURRENT_TIMESTAMP,updated_by=? WHERE shipment_id=? AND status IN ('REQUESTED','SCHEDULED','IN_COLLECTION')",actor,id);
        return Map.of("ok",true);
    }
    private Driver self(Jwt jwt){
        try {var driver=workforce.get().uri("/internal/v1/workforce-service/drivers/self").headers(h->h.setBearerAuth(jwt.getTokenValue())).retrieve().body(Driver.class);
            if(driver==null||driver.id()==null)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Conta sem motorista associado.");return driver;
        }catch(RestClientResponseException ex){if(ex.getStatusCode().value()==403)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Conta sem motorista ativo associado.");throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Não foi possível validar o motorista.");}
        catch(RestClientException ex){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Não foi possível validar o motorista.");}
    }
    private void lockEligible(UUID id){if(db.queryForList("SELECT s.id FROM shipments s WHERE s.id=? AND "+ELIGIBLE+" FOR UPDATE",id).isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);}
    private boolean collected(UUID id){return !db.queryForList("SELECT id FROM collection_requests WHERE shipment_id=? AND status='COLLECTED'",UUID.class,id).isEmpty();}
    private static String actor(Jwt jwt){return Optional.ofNullable(jwt.getClaimAsString("preferred_username")).orElse(jwt.getSubject());}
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
