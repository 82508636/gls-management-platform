package pt.glsmanagement.platform.servicecatalog;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity @Table(name="supplier_categories")
class SupplierCategory {
    @Id UUID id;
    @Column(nullable=false,length=100) String designation;
    @Column(nullable=false) boolean active;
    @Column(nullable=false,length=7) String color = "#1f5a85";
    @Version long version;
    @Column(name="created_at",nullable=false) OffsetDateTime createdAt;
    @Column(name="created_by",nullable=false) String createdBy;
    @Column(name="updated_at",nullable=false) OffsetDateTime updatedAt;
    @Column(name="updated_by",nullable=false) String updatedBy;
    protected SupplierCategory() {}
    SupplierDtos.CategoryResponse response() { return new SupplierDtos.CategoryResponse(id,designation,active,version,createdAt,createdBy,updatedAt,updatedBy,color); }
}
