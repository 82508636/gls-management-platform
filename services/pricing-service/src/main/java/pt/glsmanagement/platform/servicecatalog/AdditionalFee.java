package pt.glsmanagement.platform.servicecatalog;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.*;
import java.util.UUID;

@Entity
@Table(name="additional_fees")
class AdditionalFee {
    @Id UUID id;
    @Column(nullable=false,unique=true,length=40) String code;
    @Column(name="display_order",nullable=false) int displayOrder;
    @JdbcTypeCode(SqlTypes.JSON) @Column(nullable=false,columnDefinition="jsonb") AdditionalFeeDtos.Request configuration;
    @Version long version;
    @Column(name="created_at",nullable=false) OffsetDateTime createdAt;
    @Column(name="created_by",nullable=false,length=120) String createdBy;
    @Column(name="updated_at",nullable=false) OffsetDateTime updatedAt;
    @Column(name="updated_by",nullable=false,length=120) String updatedBy;
    protected AdditionalFee() {}
    static AdditionalFee create(AdditionalFeeDtos.Request request, String actor) {
        var fee = new AdditionalFee();
        fee.id = UUID.randomUUID();
        fee.createdAt = OffsetDateTime.now(ZoneOffset.UTC);
        fee.createdBy = actor;
        fee.update(request, actor);
        return fee;
    }
    void update(AdditionalFeeDtos.Request request, String actor) {
        code = request.code(); displayOrder = request.displayOrder(); configuration = request;
        updatedAt = OffsetDateTime.now(ZoneOffset.UTC); updatedBy = actor;
    }
    AdditionalFeeDtos.Response response() {
        return new AdditionalFeeDtos.Response(id, configuration, version, createdAt, createdBy, updatedAt, updatedBy);
    }
}
