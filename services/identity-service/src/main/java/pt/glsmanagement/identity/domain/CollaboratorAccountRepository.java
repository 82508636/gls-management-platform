package pt.glsmanagement.identity.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;

interface CollaboratorAccountRepository extends JpaRepository<CollaboratorAccount, UUID> {
    boolean existsByUserId(String userId);
    java.util.Optional<CollaboratorAccount> findByUserId(String userId);
}
