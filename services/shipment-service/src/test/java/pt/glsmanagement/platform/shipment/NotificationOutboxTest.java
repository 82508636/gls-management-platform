package pt.glsmanagement.platform.shipment;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class NotificationOutboxTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final JdbcTemplate db = mock(JdbcTemplate.class);

    @Test void recordsOnlyWhenEnabledAndEmailIsProvided() throws Exception {
        var active = new NotificationOutbox(db, mapper, true);
        var inactive = new NotificationOutbox(db, mapper, false);
        var details = mapper.readTree("{\"notificationEmail\":\"teste@example.org\"}");
        assertThat(active.shouldRecord(details)).isTrue();
        assertThat(inactive.shouldRecord(details)).isFalse();
        assertThat(active.shouldRecord(null)).isFalse();
        assertThat(active.shouldRecord(mapper.readTree("{\"notificationEmail\":\"  \"}"))).isFalse();
        assertThat(active.shouldRecord(mapper.readTree("{}"))).isFalse();
        verifyNoInteractions(db);
    }

    @Test void storesMinimalEventForTheCorrectShipment() throws Exception {
        var shipment = mock(ShipmentResponse.class);
        var shipmentId = UUID.randomUUID();
        when(shipment.id()).thenReturn(shipmentId);
        when(shipment.shipmentNumber()).thenReturn("LTFT-123");
        var details = mapper.readTree("{\"notificationEmail\":\" user@example.org \"}");
        var payload = org.mockito.ArgumentCaptor.forClass(String.class);
        new NotificationOutbox(db, mapper, true).record(shipment, details);
        verify(db).update(eq("INSERT INTO notification_outbox(id, shipment_id, payload) VALUES (?, ?, ?)"),
                any(UUID.class), eq(shipmentId), payload.capture());
        var event = mapper.readTree(payload.getValue());
        assertThat(event.path("notificationId").asText()).isNotBlank();
        assertThat(event.path("shipmentId").asText()).isEqualTo(shipmentId.toString());
        assertThat(event.path("shipmentNumber").asText()).isEqualTo("LTFT-123");
        assertThat(event.path("recipient").asText()).isEqualTo("user@example.org");
        assertThat(event.size()).isEqualTo(4);
    }
}
