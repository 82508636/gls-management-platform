package pt.glsmanagement.platform.shipment;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface ShipmentRepository extends JpaRepository<Shipment, UUID>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<Shipment> {
    List<Shipment> findByCustomerIdOrderByShipmentDateDescCreatedAtDesc(UUID customerId);
}
