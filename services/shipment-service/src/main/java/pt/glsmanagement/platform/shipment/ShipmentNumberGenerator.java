package pt.glsmanagement.platform.shipment;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

@Component
class ShipmentNumberGenerator {
    private final JdbcClient jdbc;

    ShipmentNumberGenerator(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    String next(LocalDate shipmentDate) {
        var sequence = jdbc.sql("select nextval('shipment_number_seq')").query(Long.class).single();
        return "LTFT-%d-%06d".formatted(shipmentDate.getYear(), sequence);
    }
}
