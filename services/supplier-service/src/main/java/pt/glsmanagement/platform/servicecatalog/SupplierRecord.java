package pt.glsmanagement.platform.servicecatalog;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.*;
import java.util.UUID;

@Entity @Table(name="suppliers")
class SupplierRecord {
    @Id UUID id;
    @Column(nullable=false,unique=true) long code;
    @Column(name="category_id",nullable=false) UUID categoryId;
    @Column(name="vat_country",nullable=false,length=2) String vatCountry;
    @Column(name="vat_number",length=32) String vatNumber;
    @JdbcTypeCode(SqlTypes.JSON) @Column(nullable=false,columnDefinition="jsonb") SupplierDtos.Request data;
    @Version long version;
    @Column(name="created_at",nullable=false) OffsetDateTime createdAt;
    @Column(name="created_by",nullable=false) String createdBy;
    @Column(name="updated_at",nullable=false) OffsetDateTime updatedAt;
    @Column(name="updated_by",nullable=false) String updatedBy;
    protected SupplierRecord() {}
    void update(SupplierDtos.Request request, String actor) {
        data=request; categoryId=request.categoryId(); vatCountry=request.billingAddress().country();
        vatNumber=request.vatNumber().isEmpty()?null:request.vatNumber();
        updatedAt=OffsetDateTime.now(ZoneOffset.UTC); updatedBy=actor;
    }
    SupplierDtos.Response response() { return new SupplierDtos.Response(id,code,data,version,createdAt,createdBy,updatedAt,updatedBy); }
}
