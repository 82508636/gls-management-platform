package pt.glsmanagement.identity.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name="collaborator_accounts")
class CollaboratorAccount {
    @Id UUID collaboratorId;
    @Version Long version;
    @Column(unique=true) String userId;
    @Column(nullable=false) String createdBy;
    @Column(nullable=false) Instant createdAt;
    protected CollaboratorAccount() {}
    CollaboratorAccount(UUID id, String actor) {
        collaboratorId=id; createdBy=actor; createdAt=Instant.now();
    }
}
