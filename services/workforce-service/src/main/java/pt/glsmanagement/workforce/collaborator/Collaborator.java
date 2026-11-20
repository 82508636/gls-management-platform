package pt.glsmanagement.workforce.collaborator;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.*;
import java.util.*;

@Entity @Table(name="collaborators")
class Collaborator {
    @Id UUID id;
    @Column(nullable=false,unique=true,length=32) String code;
    @Column(name="full_name",nullable=false,length=200) String fullName;
    @Column(name="account_profile_id",nullable=false,length=40) String accountProfileId;
    @Column(name="professional_category_id",length=40) String professionalCategoryId;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=10) CollaboratorDtos.Agency agency;
    @Column(nullable=false) boolean active;
    @JdbcTypeCode(SqlTypes.JSON) @Column(nullable=false,columnDefinition="jsonb") Map<String,String> details;
    @Column(name="created_at",nullable=false) OffsetDateTime createdAt;
    @Column(name="created_by",nullable=false,length=200) String createdBy;
    @Column(name="updated_at",nullable=false) OffsetDateTime updatedAt;
    @Column(name="updated_by",nullable=false,length=200) String updatedBy;
    protected Collaborator() {}
    static Collaborator create(CollaboratorDtos.Request r,long sequence,String actor) {
        var c=new Collaborator();c.id=UUID.randomUUID();c.code=String.format(Locale.ROOT,"COL-%06d",sequence);
        c.fullName=r.fullName();c.accountProfileId=r.accountProfileId();c.professionalCategoryId=r.professionalCategoryId();
        c.agency=r.agency();c.active=r.active();c.details=r.details();
        c.createdAt=OffsetDateTime.now(ZoneOffset.UTC);c.updatedAt=c.createdAt;c.createdBy=actor;c.updatedBy=actor;return c;
    }
    CollaboratorDtos.Summary summary() { return new CollaboratorDtos.Summary(id,code,fullName,accountProfileId,professionalCategoryId,agency,active,details.getOrDefault("companyEmail",""),details.getOrDefault("companyMobile","")); }
    CollaboratorDtos.Response response() { return new CollaboratorDtos.Response(id,code,new CollaboratorDtos.Request(fullName,accountProfileId,professionalCategoryId,agency,active,details),createdAt,createdBy,updatedAt,updatedBy); }
}
