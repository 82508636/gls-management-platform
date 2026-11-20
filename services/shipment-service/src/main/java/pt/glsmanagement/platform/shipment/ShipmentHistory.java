package pt.glsmanagement.platform.shipment;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import com.fasterxml.jackson.databind.JsonNode;

@Entity
@Table(name="shipment_history")
class ShipmentHistory {
    @Id UUID id;
    @Column(name="shipment_id") UUID shipmentId;
    long revision;
    @Column(name="changed_at") OffsetDateTime changedAt;
    @Column(name="changed_by") String changedBy;
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    @Column(name="before_data",columnDefinition="jsonb") JsonNode before;
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    @Column(name="after_data",columnDefinition="jsonb") JsonNode after;
    protected ShipmentHistory() {}
    ShipmentHistory(UUID shipmentId,long revision,String actor,JsonNode before,JsonNode after) {
        this.id=UUID.randomUUID();this.shipmentId=shipmentId;this.revision=revision;
        this.changedAt=OffsetDateTime.now(java.time.ZoneOffset.UTC);this.changedBy=actor;
        this.before=before;this.after=after;
    }
    public record Entry(long revision,OffsetDateTime changedAt,String changedBy,JsonNode before,JsonNode after) {}
    Entry entry(){return new Entry(revision,changedAt,changedBy,before,after);}
}
