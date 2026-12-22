package pt.glsmanagement.platform.shipment;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

/** Read-only projection of shipments currently in incident status. */
@RestController
@RequestMapping("/api/shipments/incidents")
class ShipmentIncidentController {
    private final JdbcTemplate db;
    ShipmentIncidentController(JdbcTemplate db){this.db=db;}
    @GetMapping @Transactional(readOnly=true)
    List<Map<String,Object>> list(@RequestParam(required=false) LocalDate date){
        LocalDate day=date==null?LocalDate.now(ZoneId.of("Europe/Lisbon")):date;
        return db.queryForList("""
            SELECT s.id AS "shipmentId",s.shipment_number AS "shipmentNumber",
                   s.customer_name AS "customerName",s.shipment_date AS "shipmentDate",
                   s.recipient_designation AS "recipientName",s.recipient_locality AS locality
              FROM shipments s WHERE s.shipment_status='INCIDENT' AND s.shipment_date <= ?
             ORDER BY s.shipment_date ASC,s.shipment_number ASC
            """,day);
    }
}
