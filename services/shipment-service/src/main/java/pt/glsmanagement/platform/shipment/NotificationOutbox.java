package pt.glsmanagement.platform.shipment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.UUID;

/** Records the notification in the same database transaction as the shipment. */
@Service
class NotificationOutbox {
    private final JdbcTemplate db;
    private final ObjectMapper mapper;
    private final boolean enabled;

    NotificationOutbox(JdbcTemplate db, ObjectMapper mapper,
                       @Value("${ltft.notifications.enabled:false}") boolean enabled) {
        this.db = db;
        this.mapper = mapper;
        this.enabled = enabled;
    }

    boolean shouldRecord(JsonNode details) {
        var email = details == null ? null : details.get("notificationEmail");
        return enabled && email != null && email.isTextual() && !email.asText().isBlank();
    }

    void record(ShipmentResponse shipment, JsonNode details) {
        var id = UUID.randomUUID();
        var event = new EmailEvent(id, shipment.id(), shipment.shipmentNumber(),
                details.get("notificationEmail").asText().trim());
        try {
            db.update("INSERT INTO notification_outbox(id, shipment_id, payload) VALUES (?, ?, ?)",
                    id, shipment.id(), mapper.writeValueAsString(event));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Não foi possível registar a notificação.", e);
        }
    }

    record EmailEvent(UUID notificationId, UUID shipmentId, String shipmentNumber, String recipient) {}
}
