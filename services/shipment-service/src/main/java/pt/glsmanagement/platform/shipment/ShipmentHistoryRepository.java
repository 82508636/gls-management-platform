package pt.glsmanagement.platform.shipment;
import java.util.*;
interface ShipmentHistoryRepository extends org.springframework.data.jpa.repository.JpaRepository<ShipmentHistory,UUID> {
    List<ShipmentHistory> findByShipmentIdOrderByRevisionDesc(UUID shipmentId);
}
